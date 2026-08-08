package com.example.clipstack.core.renderer

import android.media.MediaCodec
import android.media.MediaFormat
import android.view.Surface
import com.example.clipstack.core.media.VideoExtractor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.locks.Condition
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock as reentrantWithLock

/**
 * Manages MediaCodec to decode video frames into a provided Surface.
 * Decoding runs on CPU-optimized background thread (Dispatchers.Default) to avoid blocking the GL thread.
 * Uses MediaCodec for hardware-accelerated decoding when available.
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
    private var consecutiveNoOutputCount = 0
    
    @Volatile
    private var framesDecodedInSession = 0L

    @Volatile
    var lastCompletedPreviewRequestVersion = -1L
        private set

    @Volatile
    var lastCompletedPreviewPtsUs = Long.MIN_VALUE
        private set

    @Volatile
    private var running = false

    // Coroutine-based decode loop on CPU-optimized dispatcher (Default instead of IO)
    // Default is better for CPU-intensive work like video decoding
    private val decoderScope = CoroutineScope(Dispatchers.Default.limitedParallelism(1))
    private var decodeJob: Job? = null
    private val signalLock: ReentrantLock = ReentrantLock()
    private val signalCondition: Condition = signalLock.newCondition()

    // Guards all codec operations with Mutex (coroutine-friendly) so seek/flush never races with decode
    private val codecMutex = Mutex()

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

    /**
     * Forces a full decoder flush and seek, clearing any preview session state.
     * Used when transitioning from scrubbing to playback to ensure decoder doesn't
     * have buffered preview frames blocking the playback stream.
     * Suspend function for coroutine-safe locking.
     */
    suspend fun forceFlushAndSeek(positionUs: Long) {
        codecMutex.withLock {
            // Force full seek by resetting lastPtsUs state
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
            consecutiveNoOutputCount = 0
            framesDecodedInSession = 0
            decoderRequest = DecoderRequest.PlaybackSession(activeSessionId, positionUs, activeGeneration)
            signalDecoder()
        }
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
        decodeJob = decoderScope.launch {
            // Decode the first frame immediately (for preview)
            decodeOneFrame(FramePacingMode.None)

            while (running) {
                when (val request = decoderRequest) {
                    DecoderRequest.Idle -> awaitSignalSuspend()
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
                                pts == -2L -> awaitSignalSuspend()
                                pts == -1L -> {
                                    consecutiveNoOutputCount += 1
                                    if (consecutiveNoOutputCount >= NO_OUTPUT_RECOVERY_THRESHOLD) {
                                        // Decoder can get stuck with repeated TRY_AGAIN_LATER under load.
                                        // Re-signal current playback request so the loop reasserts forward progress.
                                        activeGeneration += 1L
                                        decoderRequest = request.copy(
                                            targetTimeUs = targetTimeUs.coerceAtLeast(request.targetTimeUs),
                                            generation = activeGeneration,
                                        )
                                        consecutiveNoOutputCount = 0
                                        signalDecoder()
                                    }
                                    awaitFrameBudgetSuspend()
                                }
                                else -> {
                                    consecutiveNoOutputCount = 0
                                    framesDecodedInSession += 1
                                    
                                    // Pace against the playback clock to stay in sync with audio.
                                    // The clock advances in real-time, and we must pace decoder output
                                    // to match it, otherwise video plays too fast.
                                    val clockUs = playbackClockUs?.invoke() ?: Long.MAX_VALUE
                                    
                                    if (clockUs != Long.MAX_VALUE) {
                                        // We have a valid clock - pace against it
                                        val aheadUs = pts - clockUs
                                        
                                        if (aheadUs > 2000) { // More than 2ms ahead of audio
                                            // Sleep to let audio catch up
                                            // Cap at 33ms to avoid excessive blocking
                                            val delayMs = (aheadUs / 1000).coerceIn(1, 33)
                                            delay(delayMs)
                                        } else if (aheadUs > -5000) { // Within 5ms tolerance
                                            // Very close to sync - small yield to prevent tight loop
                                            delay(1)
                                        }
                                        // If significantly behind (< -5ms), decode immediately to catch up
                                    }
                                    // If no clock (Long.MAX_VALUE), decode as fast as possible
                                }
                            }
                        } else {
                            awaitSignalSuspend()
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
                            PreviewDecodeResult.BUFFER_UNAVAILABLE -> decoderRequest = DecoderRequest.Idle
                            PreviewDecodeResult.DECODING_FORWARD -> decoderRequest = DecoderRequest.Idle
                            PreviewDecodeResult.EOS -> if (request.generation == activeGeneration) decoderRequest = DecoderRequest.Idle
                        }
                    }
                    is DecoderRequest.HoldFrameSession -> {
                        if (request.generation != activeGeneration) {
                            continue
                        }
                        when (decodeOneFrame(FramePacingMode.Hold(request.targetTimeUs))) {
                            -2L -> if (request.generation == activeGeneration) decoderRequest = DecoderRequest.Idle
                            -1L -> awaitFrameBudgetSuspend()
                            else -> if (request.generation == activeGeneration) decoderRequest = DecoderRequest.Idle
                        }
                    }
                }
            }
        }
    }

    private suspend fun awaitSignalSuspend() {
        signalLock.reentrantWithLock {
            if (running) {
                signalCondition.awaitNanos(IDLE_WAIT_NANOS)
            }
        }
        // Also yield to allow other coroutines to run
        delay(0)
    }

    private suspend fun awaitFrameBudgetSuspend() {
        // Use ReentrantLock's built-in blocking wait
        signalLock.reentrantWithLock {
            if (running) {
                signalCondition.awaitNanos(FRAME_WAIT_NANOS)
            }
        }
        // Also yield to allow other coroutines to run
        delay(0)
    }

     private suspend fun decodeOneFrame(mode: FramePacingMode): Long {
        if (isEos) return -2L

        return codecMutex.withLock {
            val codec = decoder ?: return@withLock -1L
            if (!running) return@withLock -1L

            try {
                // Feed input (non-blocking) - ALWAYS try to feed input to keep pipeline full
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

                // Get output - Use longer timeout during playback to reduce TRY_AGAIN_LATER pressure.
                // MediaCodec can take time to produce decoded frames, especially under load.
                // Preview mode (scrubbing): 1ms timeout (faster)
                // Playback mode: 10ms timeout (balanced between responsiveness and CPU)
                val timeoutUs = when (mode) {
                    is FramePacingMode.Preview -> 1000L      // 1ms - aggressive for scrubbing
                    is FramePacingMode.Playback -> 10_000L   // 10ms - balanced
                    else -> 1000L                             // 1ms - default fast
                }
                val info = MediaCodec.BufferInfo()
                val outputIndex = codec.dequeueOutputBuffer(info, timeoutUs)

                when (outputIndex) {
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val fmt = codec.outputFormat
                        outputWidth = if (fmt.containsKey(MediaFormat.KEY_WIDTH)) fmt.getInteger(MediaFormat.KEY_WIDTH) else 0
                        outputHeight = if (fmt.containsKey(MediaFormat.KEY_HEIGHT)) fmt.getInteger(MediaFormat.KEY_HEIGHT) else 0
                    }
                    MediaCodec.INFO_TRY_AGAIN_LATER -> return@withLock -1L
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
                                return@withLock info.presentationTimeUs
                            }
                        }
                    }
                }
            } catch (e: RuntimeException) {
                // Codec might be in an inconsistent state during a concurrent flush() or stop().
                // We catch all RuntimeExceptions (like IllegalStateException or CodecException)
                // to prevent crashes during rapid scrubbing.
                return@withLock -1L
            }
            return@withLock -1L
        }
    }

    suspend fun seekTo(positionUs: Long) {
        codecMutex.withLock {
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
                return@withLock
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
                return@withLock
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

    private suspend fun decodePreviewFrame(
        request: DecoderRequest.PreviewSession,
        mode: FramePacingMode.Preview,
    ): PreviewDecodeResult {
        if (request.generation != activeGeneration) {
            return PreviewDecodeResult.COMPLETED
        }
        codecMutex.withLock {
            val positionUs = request.targetTimeUs
            
            // OPTIMIZATION: Skip this preview frame if a newer request came in
            // This prevents decoding outdated frames during rapid scrubbing
            if (request.generation != activeGeneration) {
                return@withLock PreviewDecodeResult.COMPLETED  // Skip outdated request
            }
            
            if (!isEos && lastPtsUs >= 0 && kotlin.math.abs(positionUs - lastPtsUs) < 33_000L) {
                lastCompletedPreviewPtsUs = lastPtsUs
                return@withLock PreviewDecodeResult.COMPLETED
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

    suspend fun release() {
        running = false
        signalDecoder()
        decodeJob?.cancel()
        codecMutex.withLock {
            decoder?.stop()
            decoder?.release()
            decoder = null
        }
    }

    private fun signalDecoder() {
        signalLock.reentrantWithLock {
            signalCondition.signalAll()
        }
    }

    companion object {
        private const val IDLE_WAIT_NANOS = 50_000_000L
        private const val FRAME_WAIT_NANOS = 8_000_000L
        private const val NO_OUTPUT_RECOVERY_THRESHOLD = 6
    }
}

internal enum class PreviewDecodeResult {
    COMPLETED,
    BUFFER_UNAVAILABLE,
    DECODING_FORWARD,
    EOS,
}
