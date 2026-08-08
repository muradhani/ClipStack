package com.example.clipstack.core.renderer

import android.content.Context
import android.graphics.SurfaceTexture
import android.media.MediaFormat
import android.media.MediaExtractor
import android.opengl.GLES30
import android.view.Surface
import com.example.clipstack.core.media.VideoColorInfo
import com.example.clipstack.core.media.VideoExtractor
import com.example.clipstack.core.opengl.TextureUtils
import com.example.clipstack.domain.VideoClip

/**
 * Orchestrates decoding and rendering of a single video clip.
 * Decoding runs on a background thread; the GL thread only draws the latest frame.
 */
class ClipRenderer(
    private val context: Context,
    val clip: VideoClip
) : SurfaceTexture.OnFrameAvailableListener {
    private var playbackSessionId = 0L
    private var holdSessionId = 0L
    private var previewSessionId = 0L

    private var surfaceTexture: SurfaceTexture? = null
    private var decoder: VideoDecoder? = null
    private val oesRenderer = OesRenderer()
    private val surfaceLatch = VideoSurfaceLatch()
    private var textureId: Int = 0
    private val stMatrix = FloatArray(16).apply { android.opengl.Matrix.setIdentityM(this, 0) }
    private var videoColorInfo: VideoColorInfo = VideoColorInfo(null, null, null)

    var videoWidth = 0
        private set
    var videoHeight = 0
        private set
    private var rotation = 0

    private var lastPresentedPreviewRequestVersion = Long.MIN_VALUE
    private var lastPresentedFrame: PresentedFrame? = null
    private var activePausedTargetUs = Long.MIN_VALUE
    private var playbackStarted = false
    private var activePreviewTargetUs = Long.MIN_VALUE
    private var activePreviewVersion = Long.MIN_VALUE

    /** Set by the engine to provide real-time playback position for frame pacing. */
    var playbackClockUs: (() -> Long)? = null
        set(value) {
            field = value
            decoder?.playbackClockUs = value
        }

    fun prepare() {
        textureId = TextureUtils.createExternalTexture()
        surfaceTexture = SurfaceTexture(textureId)
        surfaceTexture?.setOnFrameAvailableListener(this)

        val extractor = VideoExtractor(context, clip.uri)
        videoColorInfo = extractor.videoColorInfo()

        // Read video dimensions and rotation
        val format = extractor.videoFormat
        val w = format?.getInteger(MediaFormat.KEY_WIDTH) ?: 0
        val h = format?.getInteger(MediaFormat.KEY_HEIGHT) ?: 0
        rotation = if (format?.containsKey(MediaFormat.KEY_ROTATION) == true) {
            format.getInteger(MediaFormat.KEY_ROTATION)
        } else {
            0
        }

        if (rotation == 90 || rotation == 270) {
            videoWidth = h; videoHeight = w
        } else {
            videoWidth = w; videoHeight = h
        }

        decoder = VideoDecoder(extractor, Surface(surfaceTexture))
        decoder?.start()

        oesRenderer.setup()

        // Refine dimensions once decoder reports output format
        decoder?.let { d ->
            if (d.outputWidth > 0 && d.outputHeight > 0) {
                applyOutputDimensions(d.outputWidth, d.outputHeight)
            }
        }
    }

    override fun onFrameAvailable(st: SurfaceTexture?) {
        surfaceLatch.onFrameAvailable(st?.timestamp ?: Long.MIN_VALUE)
    }

    /**
     * Renders the latest available frame. Non-blocking on GL thread.
     * @param targetTimeUs audio clock in µs. Passed to decoder for pacing.
     */
    fun startPlayback(targetTimeUs: Long) {
        if (!playbackStarted) {
            playbackSessionId += 1L
            playbackStarted = true
        }
        activePausedTargetUs = Long.MIN_VALUE
        decoder?.startPlaybackSession(playbackSessionId, targetTimeUs)
    }

    /**
     * Forces a full decoder flush and starts playback from the given position.
     * Used when transitioning from preview/scrubbing to playback to ensure
     * decoder clears any buffered preview frames.
     */
    suspend fun flushAndStartPlayback(targetTimeUs: Long) {
        if (!playbackStarted) {
            playbackSessionId += 1L
            playbackStarted = true
        }
        activePausedTargetUs = Long.MIN_VALUE
        decoder?.forceFlushAndSeek(targetTimeUs)
    }

    internal fun render(modelMatrix: FloatArray): PresentedFrame? {
        val decoderRef = decoder
        // Refine dimensions from codec output (more reliable than extractor)
        decoder?.let { d ->
            if (d.outputWidth > 0 && videoWidth == 0) {
                applyOutputDimensions(d.outputWidth, d.outputHeight)
            }
        }

        // Grab the latest decoded frame (non-blocking)
        val presentedFrame = surfaceTexture?.let { texture ->
            surfaceLatch.latch(
                surfaceTexture = AndroidSurfaceTextureAdapter(texture),
                allowRecoveryWithoutCallback = true,
                transformMatrix = stMatrix,
            )
        }
        if (presentedFrame != null) {
            lastPresentedFrame = presentedFrame.copy(ptsUs = decoderRef?.lastPtsUs ?: Long.MIN_VALUE)
        }
        if (surfaceLatch.hasPresentedFrame()) {
            lastPresentedPreviewRequestVersion = Long.MIN_VALUE
        }

        oesRenderer.draw(textureId, stMatrix, modelMatrix, videoColorInfo)
        return lastPresentedFrame
    }

    internal fun renderPausedFrame(
        modelMatrix: FloatArray,
        targetTimeUs: Long,
    ): PresentedFrame? {
        playbackStarted = false
        val decoderRef = decoder
        if (activePausedTargetUs != targetTimeUs) {
            holdSessionId += 1L
            activePausedTargetUs = targetTimeUs
            decoderRef?.startHoldFrameSession(holdSessionId, targetTimeUs)
        }

        decoderRef?.let { d ->
            if (d.outputWidth > 0 && videoWidth == 0) {
                applyOutputDimensions(d.outputWidth, d.outputHeight)
            }
        }

        val presentedFrame = surfaceTexture?.let { texture ->
            surfaceLatch.latch(
                surfaceTexture = AndroidSurfaceTextureAdapter(texture),
                allowRecoveryWithoutCallback = true,
                transformMatrix = stMatrix,
            )
        }
        if (presentedFrame != null) {
            lastPresentedFrame = presentedFrame.copy(ptsUs = decoderRef?.lastPtsUs ?: Long.MIN_VALUE)
        }
        if (surfaceLatch.hasPresentedFrame()) {
            lastPresentedPreviewRequestVersion = Long.MIN_VALUE
        }

        oesRenderer.draw(textureId, stMatrix, modelMatrix, videoColorInfo)
        return lastPresentedFrame
    }

    internal fun renderPreview(
        modelMatrix: FloatArray,
        targetTimeUs: Long,
        requestVersion: Long,
        anchorToStart: Boolean,
    ): PresentedFrame? {
        playbackStarted = false
        activePausedTargetUs = Long.MIN_VALUE

        // Only start a new decode session if target or version changed.
        // This prevents canceling an in-progress decode on every Choreographer frame.
        if (activePreviewTargetUs != targetTimeUs || activePreviewVersion != requestVersion) {
            activePreviewTargetUs = targetTimeUs
            activePreviewVersion = requestVersion
            previewSessionId += 1L
            val seekMode = if (anchorToStart) {
                MediaExtractor.SEEK_TO_CLOSEST_SYNC
            } else {
                MediaExtractor.SEEK_TO_PREVIOUS_SYNC
            }
            decoder?.startPreviewSession(previewSessionId, targetTimeUs, requestVersion, seekMode)
        }

        decoder?.let { d ->
            if (d.outputWidth > 0 && videoWidth == 0) {
                applyOutputDimensions(d.outputWidth, d.outputHeight)
            }
        }

        val presentedFrame = surfaceTexture?.let { texture ->
            surfaceLatch.latch(
                surfaceTexture = AndroidSurfaceTextureAdapter(texture),
                previewRequestVersion = requestVersion,
                allowRecoveryWithoutCallback = true,
                transformMatrix = stMatrix,
            )
        }
        if (presentedFrame != null && decoder?.lastCompletedPreviewRequestVersion == requestVersion) {
            lastPresentedPreviewRequestVersion = requestVersion
        }

        oesRenderer.draw(textureId, stMatrix, modelMatrix, videoColorInfo)
        val decoderRef = decoder ?: return null
        return if (presentedFrame != null && lastPresentedPreviewRequestVersion == requestVersion) {
            presentedFrame.copy(
                ptsUs = decoderRef.lastCompletedPreviewPtsUs,
                previewRequestVersion = requestVersion,
            ).also { lastPresentedFrame = it }
        } else {
            lastPresentedFrame
        }
    }

    private fun applyOutputDimensions(ow: Int, oh: Int) {
        if (rotation == 90 || rotation == 270) {
            videoWidth = oh; videoHeight = ow
        } else {
            videoWidth = ow; videoHeight = oh
        }
    }

    suspend fun seekTo(positionUs: Long) {
        decoder?.seekTo(positionUs)
        lastPresentedPreviewRequestVersion = Long.MIN_VALUE
        activePausedTargetUs = Long.MIN_VALUE
        activePreviewTargetUs = Long.MIN_VALUE
        activePreviewVersion = Long.MIN_VALUE
        lastPresentedFrame = null
        surfaceLatch.clear()
    }

    fun cleanup() {
        surfaceTexture?.release()
        oesRenderer.release()
        if (textureId != 0) {
            GLES30.glDeleteTextures(1, intArrayOf(textureId), 0)
            textureId = 0
        }
    }

    suspend fun release() {
        decoder?.release()
        cleanup()
    }
}
