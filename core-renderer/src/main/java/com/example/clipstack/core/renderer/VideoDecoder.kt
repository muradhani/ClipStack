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

    /**
     * Provides the current playback position in microseconds.
     * Used to pace frame rendering during playback so video stays in sync with audio.
     */
    @Volatile
    var playbackClockUs: (() -> Long)? = null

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
    private var decoderRequest: DecoderRequest = DecoderRequest.Idle

    @Volatile
    private var lastRequestedTargetUs = -1L

    @Volatile
    private var activeGeneration = 0L

    @Volatile
    private var activeSessionId = 0L

    @Volatile
    private var lastRenderedPlaybackPtsUs = Long.MIN_VALUE

    @Volatile
    var lastCompletedPreviewRequestVersion = -1L
        private set

    @Volatile
    var lastCompletedPreviewPtsUs = Long.MIN_VALUE
        private set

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
    fun startPlaybackSession(sessionId: Long, timeUs: Long) {
        if (decoderRequest is DecoderRequest.HoldFrameSession
            && timeUs >= 0
            && lastRequestedTargetUs >= 0
            && kotlin.math.abs(timeUs - lastRequestedTargetUs) < 33_000L
            && activeSessionId == sessionId
        ) {
            return
        }
        if (decoderRequest is DecoderRequest.PlaybackSession
            && timeUs >= 0
            && lastRequestedTargetUs >= 0
            && timeUs <= lastRequestedTargetUs
            && kotlin.math.abs(timeUs - lastRequestedTargetUs) < 33_000L
            && activeSessionId == sessionId
        ) {
            return
        }
        activeGeneration += 1L
        activeSessionId = sessionId
        lastRequestedTargetUs = timeUs
        targetTimeUs = timeUs
        lastCompletedPreviewRequestVersion = -1L
        lastCompletedPreviewPtsUs = Long.MIN_VALUE
        lastRenderedPlaybackPtsUs = Long.MIN_VALUE
        decoderRequest = if (timeUs >= 0) {
            DecoderRequest.PlaybackSession(sessionId, timeUs, activeGeneration)
        } else {
            DecoderRequest.Idle
        }
        signalDecoder()
    }

    fun startHoldFrameSession(sessionId: Long, timeUs: Long) {
        if (decoderRequest is DecoderRequest.HoldFrameSession
            && lastRequestedTargetUs >= 0
            && kotlin.math.abs(timeUs - lastRequestedTargetUs) < 33_000L
            && activeSessionId == sessionId
        ) {
            return
        }
        activeGeneration += 1L
        activeSessionId = sessionId
        lastRequestedTargetUs = timeUs
        targetTimeUs = timeUs
        lastCompletedPreviewRequestVersion = -1L
        lastCompletedPreviewPtsUs = Long.MIN_VALUE
        lastRenderedPlaybackPtsUs = Long.MIN_VALUE
        decoderRequest = DecoderRequest.HoldFrameSession(sessionId, timeUs, activeGeneration)
        signalDecoder()
    }

    fun startPreviewSession(sessionId: Long, timeUs: Long, requestVersion: Long, seekMode: Int) {
        activeGeneration += 1L
        activeSessionId = sessionId
        lastRequestedTargetUs = timeUs
        targetTimeUs = timeUs
        lastRenderedPlaybackPtsUs = Long.MIN_VALUE
        decoderRequest = DecoderRequest.PreviewSession(sessionId, timeUs, requestVersion, activeGeneration, seekMode)
        signalDecoder()
    }

    private fun startDecodeLoop() {
        decodeThread = Thread({
            // Decode the first frame immediately (for preview)
            decodeOneFrame(FramePacingMode.None)

            while (running) {
                when (val request = decoderRequest) {
                    DecoderRequest.Idle -> awaitSignal()
                    is DecoderRequest.PlaybackSession -> {
                        if (request.generation != activeGeneration) {
                            continue
                        }
                        val mode = FramePacingMode.Playback(
                            targetTimeUs = request.targetTimeUs,
                            lastRenderedPlaybackPtsUs = lastRenderedPlaybackPtsUs,
                        )
                        if (request.targetTimeUs >= 0) {
                            val pts = decodeOneFrame(mode)
                            when {
                                pts == -2L -> awaitSignal()
                                pts == -1L -> awaitFrameBudget()
                                else -> {
                                    // Pace against the playback clock to stay in sync with audio
                                    val clockUs = playbackClockUs?.invoke() ?: Long.MAX_VALUE
                                    val aheadUs = pts - clockUs
                                    if (aheadUs > 2000) { // >2ms ahead of clock
                                        Thread.sleep(aheadUs / 1000, ((aheadUs % 1000) * 1000).toInt())
                                    }
                                }
                            }
                        } else {
                            awaitSignal()
                        }
                    }
                    is DecoderRequest.PreviewSession -> {
                        if (request.generation != activeGeneration) {
                            continue
                        }
                        when (decodePreviewFrame(request, FramePacingMode.Preview(request.targetTimeUs))) {
                            PreviewDecodeResult.COMPLETED -> {
                                lastCompletedPreviewRequestVersion = request.requestVersion
                                lastCompletedPreviewPtsUs = lastPtsUs
                                if (request.generation == activeGeneration) {
                                    decoderRequest = DecoderRequest.Idle
                                }
                            }
                            PreviewDecodeResult.BUFFER_UNAVAILABLE -> { /* decodeOneFrame already waited 8ms internally */ }
                            PreviewDecodeResult.DECODING_FORWARD -> { /* continue immediately to decode next frame */ }
                            PreviewDecodeResult.EOS -> if (request.generation == activeGeneration) decoderRequest = DecoderRequest.Idle
                        }
                    }
                    is DecoderRequest.HoldFrameSession -> {
                        if (request.generation != activeGeneration) {
                            continue
                        }
                        when (decodeOneFrame(FramePacingMode.Hold(request.targetTimeUs))) {
                            -2L -> if (request.generation == activeGeneration) decoderRequest = DecoderRequest.Idle
                            -1L -> awaitFrameBudget()
                            else -> if (request.generation == activeGeneration) decoderRequest = DecoderRequest.Idle
                        }
                    }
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
    private fun decodeOneFrame(mode: FramePacingMode): Long {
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
                            val shouldRender = info.size != 0 && FramePacingPolicy.renderDecision(
                                mode = mode,
                                framePtsUs = info.presentationTimeUs,
                            ) == FrameRenderDecision.RENDER
                            codec.releaseOutputBuffer(outputIndex, shouldRender)
                            if (info.size != 0) {
                                lastPtsUs = info.presentationTimeUs
                                if (shouldRender && mode is FramePacingMode.Playback) {
                                    lastRenderedPlaybackPtsUs = info.presentationTimeUs
                                }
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
            val currentRequest = decoderRequest
            // Short-circuit for active playback: only when seeking forward or to a nearby position.
            // Backward seeks (e.g., trim loop restart) require a full flush+seek.
            if (currentRequest is DecoderRequest.PlaybackSession && positionUs >= 0L
                && !isEos && lastPtsUs >= 0 && positionUs >= lastPtsUs - 33_000L) {
                lastRequestedTargetUs = positionUs
                targetTimeUs = positionUs
                activeGeneration += 1L
                lastRenderedPlaybackPtsUs = Long.MIN_VALUE
                decoderRequest = currentRequest.copy(
                    targetTimeUs = positionUs,
                    generation = activeGeneration,
                )
                signalDecoder()
                return
            }
            // Already near the requested frame; keep decoding state hot.
            if (!isEos && lastPtsUs >= 0
                && kotlin.math.abs(positionUs - lastPtsUs) < 33_000L) {
                lastRequestedTargetUs = positionUs
                targetTimeUs = positionUs
                activeGeneration += 1L
                activeSessionId += 1L
                lastRenderedPlaybackPtsUs = Long.MIN_VALUE
                decoderRequest = DecoderRequest.PlaybackSession(activeSessionId, positionUs, activeGeneration)
                signalDecoder()
                return
            }
            // Full seek for backward, large jumps, EOS, or no frame decoded yet
            isEos = false
            lastPtsUs = -1L
            extractor.seekTo(positionUs, android.media.MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            decoder?.flush()
            lastRequestedTargetUs = positionUs
            targetTimeUs = positionUs
            lastCompletedPreviewRequestVersion = -1L
            lastCompletedPreviewPtsUs = Long.MIN_VALUE
            activeGeneration += 1L
            activeSessionId += 1L
            lastRenderedPlaybackPtsUs = Long.MIN_VALUE
            decoderRequest = DecoderRequest.PlaybackSession(activeSessionId, positionUs, activeGeneration)
            signalDecoder()
        }
    }

    private fun decodePreviewFrame(
        request: DecoderRequest.PreviewSession,
        mode: FramePacingMode.Preview,
    ): PreviewDecodeResult {
        synchronized(codecLock) {
            val positionUs = request.targetTimeUs
            if (!isEos && lastPtsUs >= 0 && kotlin.math.abs(positionUs - lastPtsUs) < 33_000L) {
                lastCompletedPreviewPtsUs = lastPtsUs
                return PreviewDecodeResult.COMPLETED
            }
            if (lastPtsUs == -1L || positionUs < lastPtsUs || positionUs - lastPtsUs > 100_000L || isEos) {
                isEos = false
                lastPtsUs = -1L
                extractor.seekTo(positionUs, request.seekMode)
                decoder?.flush()
            }
        }

        return when (val ptsUs = decodeOneFrame(mode)) {
            -2L -> PreviewDecodeResult.EOS
            -1L -> PreviewDecodeResult.BUFFER_UNAVAILABLE
            else -> {
                if (FramePacingPolicy.completionDecision(mode, ptsUs) == FrameCompletionDecision.COMPLETE) {
                    lastCompletedPreviewPtsUs = ptsUs
                    PreviewDecodeResult.COMPLETED
                } else {
                    PreviewDecodeResult.DECODING_FORWARD
                }
            }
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

    private fun awaitFrameBudget() {
        signalLock.withLock {
            if (running) {
                signalCondition.awaitNanos(FRAME_WAIT_NANOS)
            }
        }
    }

    companion object {
        private const val IDLE_WAIT_NANOS = 50_000_000L
        private const val FRAME_WAIT_NANOS = 8_000_000L
    }
}

internal enum class PreviewDecodeResult {
    COMPLETED,
    BUFFER_UNAVAILABLE,
    DECODING_FORWARD,
    EOS,
}
