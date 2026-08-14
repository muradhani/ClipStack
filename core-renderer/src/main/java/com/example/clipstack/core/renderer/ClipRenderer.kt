package com.example.clipstack.core.renderer

import android.content.Context
import android.graphics.SurfaceTexture
import android.media.MediaFormat
import android.opengl.GLES30
import android.view.Surface
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.example.clipstack.core.media.VideoColorInfo
import com.example.clipstack.core.media.VideoExtractor
import com.example.clipstack.core.opengl.TextureUtils
import com.example.clipstack.domain.VideoClip
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Orchestrates decoding and rendering of a single video clip.
 * Decoding runs on a background thread; the GL thread only draws the latest frame.
 */
class ClipRenderer(
    private val context: Context,
    val clip: VideoClip
) : SurfaceTexture.OnFrameAvailableListener {
    private var surfaceTexture: SurfaceTexture? = null
    private var player: ExoPlayer? = null
    private var playerLooper: Looper? = null
    private var lastDurationMs: Long = 0L
    @Volatile private var lastPositionMs: Long = 0L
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
    private var activePreviewTargetUs = Long.MIN_VALUE
    private var activePreviewVersion = Long.MIN_VALUE

    /** Set by the engine to provide real-time playback position for frame pacing. */
    var playbackClockUs: (() -> Long)? = null

    fun prepare(isMasterAudio: Boolean = false) {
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
        extractor.release()

        player = ExoPlayer.Builder(context).build().apply {
            setVideoSurface(Surface(surfaceTexture))
            setMediaItem(MediaItem.fromUri(clip.uri))
            repeatMode = Player.REPEAT_MODE_OFF
            playWhenReady = false
            volume = if (isMasterAudio) 1.0f else 0.0f
            prepare()
        }
        playerLooper = player?.applicationLooper

        oesRenderer.setup()
    }

    private suspend fun runOnPlayerThreadSuspend(action: () -> Unit) {
        val looper = playerLooper ?: return
        if (Looper.myLooper() == looper) {
            action()
        } else {
            suspendCancellableCoroutine<Unit> { cont ->
                Handler(looper).post {
                    action()
                    cont.resume(Unit)
                }
            }
        }
    }

    private fun runOnPlayerThread(action: () -> Unit) {
        val looper = playerLooper ?: return
        if (Looper.myLooper() == looper) {
            action()
        } else {
            Handler(looper).post(action)
        }
    }

    override fun onFrameAvailable(st: SurfaceTexture?) {
        surfaceLatch.onFrameAvailable(st?.timestamp ?: Long.MIN_VALUE)
    }

    fun startPlayback(targetTimeUs: Long) {
        activePausedTargetUs = Long.MIN_VALUE
        player?.let { p ->
            if (kotlin.math.abs(p.currentPosition * 1000 - targetTimeUs) > 100_000L) {
                p.seekTo(targetTimeUs / 1000)
            }
            p.playWhenReady = true
        }
    }

    suspend fun flushAndStartPlayback(targetTimeUs: Long) {
        activePausedTargetUs = Long.MIN_VALUE
        runOnPlayerThreadSuspend {
            player?.seekTo(targetTimeUs / 1000)
            player?.playWhenReady = true
        }
    }

    internal fun render(modelMatrix: FloatArray): PresentedFrame? {
        val playerRef = player
        if (playerRef != null) {
            lastPositionMs = playerRef.currentPosition
            lastDurationMs = playerRef.duration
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
            lastPresentedFrame = presentedFrame.copy(ptsUs = lastPositionMs * 1000)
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
        val playerRef = player
        if (playerRef != null) {
            lastPositionMs = playerRef.currentPosition
            lastDurationMs = playerRef.duration
        }
        if (activePausedTargetUs != targetTimeUs) {
            activePausedTargetUs = targetTimeUs
            playerRef?.pause()
            playerRef?.seekTo(targetTimeUs / 1000)
        }

        val presentedFrame = surfaceTexture?.let { texture ->
            surfaceLatch.latch(
                surfaceTexture = AndroidSurfaceTextureAdapter(texture),
                allowRecoveryWithoutCallback = true,
                transformMatrix = stMatrix,
            )
        }
        if (presentedFrame != null) {
            lastPresentedFrame = presentedFrame.copy(ptsUs = lastPositionMs * 1000)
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
    ): PresentedFrame? {
        val playerRef = player
        if (playerRef != null) {
            lastPositionMs = playerRef.currentPosition
            lastDurationMs = playerRef.duration
        }
        activePausedTargetUs = Long.MIN_VALUE

        // Only start a new decode session if target or version changed.
        if (activePreviewTargetUs != targetTimeUs || activePreviewVersion != requestVersion) {
            activePreviewTargetUs = targetTimeUs
            activePreviewVersion = requestVersion
            playerRef?.pause()
            playerRef?.seekTo(targetTimeUs / 1000)
        }

        val presentedFrame = surfaceTexture?.let { texture ->
            surfaceLatch.latch(
                surfaceTexture = AndroidSurfaceTextureAdapter(texture),
                previewRequestVersion = requestVersion,
                allowRecoveryWithoutCallback = true,
                transformMatrix = stMatrix,
            )
        }

        oesRenderer.draw(textureId, stMatrix, modelMatrix, videoColorInfo)
        
        // With ExoPlayer, we don't have a direct "last completed version" from decoder.
        // We can assume if the latch returned a frame with the correct version, it's the one.
        // SurfaceLatch.latch might need refinement for ExoPlayer, but for now we simplify.
        
        if (presentedFrame != null) {
            lastPresentedFrame = presentedFrame.copy(
                ptsUs = lastPositionMs * 1000,
                previewRequestVersion = requestVersion,
            )
            lastPresentedPreviewRequestVersion = requestVersion
        }
        
        return lastPresentedFrame
    }

    private fun applyOutputDimensions(ow: Int, oh: Int) {
        if (rotation == 90 || rotation == 270) {
            videoWidth = oh; videoHeight = ow
        } else {
            videoWidth = ow; videoHeight = oh
        }
    }

    suspend fun seekTo(positionUs: Long) {
        runOnPlayerThreadSuspend {
            player?.seekTo(positionUs / 1000)
        }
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
        player?.release()
        player = null
    }

    suspend fun release() {
        cleanup()
    }

    fun setVolume(volume: Float) {
        runOnPlayerThread {
            player?.volume = volume
        }
    }

    fun getDurationMs(): Long = lastDurationMs
    
    fun getCurrentPositionMs(): Long = lastPositionMs
}
