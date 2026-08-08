package com.example.clipstack.core.renderer

import android.media.MediaCodec
import android.media.MediaFormat
import android.view.Surface
import com.example.clipstack.core.media.VideoExtractor
import java.util.concurrent.locks.Condition
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Manages MediaCodec to decode video frames into a provided Surface.
 * Decoding runs on a dedicated background thread to avoid blocking the GL thread.
 */
class VideoDecoder(
    private val extractor: VideoExtractor,
    private val outputSurface: Surface
) {
    private var decoder: MediaCodec? = null
    private var isEos = false

    /** Actual output dimensions (updated when output format changes). */
    var outputWidth = 0
        private set
    var outputHeight = 0
        private set

    @Volatile
    var lastPtsUs = -1L
        private set

    @Volatile
    private var targetTimeUs = -1L

    @Volatile
    private var running = false

    private var decodeThread: Thread? = null
    private val signalLock: ReentrantLock = ReentrantLock()
    private val signalCondition: Condition = signalLock.newCondition()

    // Guards all codec operations so seek/flush never races with decode
    private val codecLock = Object()

    fun start() {
        val format = extractor.videoFormat ?: throw IllegalStateException("No video track found")
        val mime = format.getString(MediaFormat.KEY_MIME) ?: throw IllegalStateException("No mime type")
        
        decoder = MediaCodec.createDecoderByType(mime)
        decoder?.configure(format, outputSurface, null, 0)
        decoder?.start()
        running = true
        startDecodeLoop()
    }

    /**
     * Sets the target playback time. The decode thread will continuously decode
     * frames until caught up to this target.
     * Set to -1 to pause decoding after the current frame.
     */
    fun setTargetTime(timeUs: Long) {
        targetTimeUs = timeUs
        signalDecoder()
    }

    private fun startDecodeLoop() {
        decodeThread = Thread({
            // Decode the first frame immediately (for preview)
            decodeOneFrame()

            while (running) {
                val target = targetTimeUs
                if (target >= 0 && lastPtsUs < target) {
                    when (decodeOneFrame()) {
                        -2L -> awaitSignal()
                        -1L -> Thread.yield()
                    }
                } else if (target >= 0 && lastPtsUs >= target) {
                    awaitSignal()
                } else {
                    awaitSignal()
                }
            }
        }, "VideoDecodeThread").apply {
            priority = Thread.MAX_PRIORITY - 1
            start()
        }
    }

    /**
     * Decodes one frame. Returns PTS in µs, -1 if no frame available, -2 if EOS.
     */
    private fun decodeOneFrame(): Long {
        if (isEos) return -2L

        synchronized(codecLock) {
            val codec = decoder ?: return -1L
            if (!running) return -1L

            try {
                // Feed input (non-blocking)
                val inputIndex = codec.dequeueInputBuffer(0)
                if (inputIndex >= 0) {
                    val inputBuffer = codec.getInputBuffer(inputIndex)!!
                    val sampleSize = extractor.readSampleData(inputBuffer, 0)
                    if (sampleSize < 0) {
                        codec.queueInputBuffer(inputIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        isEos = true
                    } else {
                        codec.queueInputBuffer(inputIndex, 0, sampleSize, extractor.getSampleTime(), 0)
                        extractor.advance()
                    }
                }

                // Get output (brief wait for frame)
                val info = MediaCodec.BufferInfo()
                val outputIndex = codec.dequeueOutputBuffer(info, 8000)

                when (outputIndex) {
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val fmt = codec.outputFormat
                        outputWidth = if (fmt.containsKey(MediaFormat.KEY_WIDTH)) fmt.getInteger(MediaFormat.KEY_WIDTH) else 0
                        outputHeight = if (fmt.containsKey(MediaFormat.KEY_HEIGHT)) fmt.getInteger(MediaFormat.KEY_HEIGHT) else 0
                    }
                    MediaCodec.INFO_TRY_AGAIN_LATER -> return -1L
                    else -> {
                        if (outputIndex >= 0) {
                            val isEosFrame = (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                            if (isEosFrame) isEos = true
                            // Only render frames near the seek target to the
                            // SurfaceTexture — skip earlier frames so the
                            // preview jumps directly to the target instead of
                            // showing a fast-forward effect during seeks.
                            val target = targetTimeUs
                            val nearTarget = target < 0
                                    || info.presentationTimeUs >= target - 100_000L
                            val doRender = info.size != 0 && nearTarget
                            codec.releaseOutputBuffer(outputIndex, doRender)
                            if (info.size != 0) {
                                lastPtsUs = info.presentationTimeUs
                                return info.presentationTimeUs
                            }
                        }
                    }
                }
            } catch (e: RuntimeException) {
                // Codec might be in an inconsistent state during a concurrent flush() or stop().
                // We catch all RuntimeExceptions (like IllegalStateException or CodecException)
                // to prevent crashes during rapid scrubbing.
                return -1L
            }
            return -1L
        }
    }

    fun seekTo(positionUs: Long) {
        synchronized(codecLock) {
            // Already at (or very near) the target — just update, no flush needed.
            // This avoids an expensive re-decode from the nearest keyframe when
            // resuming playback right after scrubbing.
            if (!isEos && lastPtsUs >= 0
                && kotlin.math.abs(positionUs - lastPtsUs) < 100_000L) {
                targetTimeUs = positionUs
                signalDecoder()
                return
            }
            // For small forward seeks while actively decoding, just advance the
            // target instead of flushing — avoids the expensive codec flush that
            // causes the preview to freeze during rapid scrubbing.
            if (!isEos && lastPtsUs >= 0 && positionUs > lastPtsUs
                && positionUs - lastPtsUs < 3_000_000L) {
                targetTimeUs = positionUs
                signalDecoder()
                return
            }
            // Full seek for backward, large jumps, EOS, or no frame decoded yet
            isEos = false
            lastPtsUs = -1L
            extractor.seekTo(positionUs, android.media.MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            decoder?.flush()
            targetTimeUs = positionUs
            signalDecoder()
        }
    }

    fun release() {
        running = false
        signalDecoder()
        decodeThread?.join(500)
        decodeThread = null
        synchronized(codecLock) {
            decoder?.stop()
            decoder?.release()
            decoder = null
        }
    }

    private fun signalDecoder() {
        signalLock.withLock {
            signalCondition.signalAll()
        }
    }

    private fun awaitSignal() {
        signalLock.withLock {
            if (running) {
                signalCondition.awaitNanos(IDLE_WAIT_NANOS)
            }
        }
    }

    companion object {
        private const val IDLE_WAIT_NANOS = 50_000_000L
    }
}
