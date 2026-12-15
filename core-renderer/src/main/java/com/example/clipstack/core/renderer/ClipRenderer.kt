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
    @Volatile private var lastDurationMs: Long = 0L
    // Non-master clips (gameplay) loop so a short clip keeps covering the whole
    // video, matching what the exporter does.
    private var loops = false
    /** Timeline position at which a looping clip starts from its own beginning. */
    var loopOriginMs: () -> Long = { 0L }
    @Volatile private var lastPositionMs: Long = 0L
    private val oesRenderer = OesRenderer()
    private val surfaceLatch = VideoSurfaceLatch()
    private var textureId: Int = 0
    private val stMatrix = FloatArray(16).apply { android.opengl.Matrix.setIdentityM(this, 0) }
    private val croppedStMatrix = FloatArray(16)
    private val cropMatrix = FloatArray(16)
    private var videoColorInfo: VideoColorInfo = VideoColorInfo(null, null, null)

    var videoWidth = 0
        private set
    var videoHeight = 0
        private set
    private var rotation = 0

    private var lastPresentedPreviewRequestVersion = Long.MIN_VALUE
    private var activePausedTargetUs = Long.MIN_VALUE
    private var activePreviewTargetUs = Long.MIN_VALUE
    private var activePreviewVersion = Long.MIN_VALUE

    fun prepare(isMasterAudio: Boolean = false) {
        loops = !isMasterAudio
        textureId = TextureUtils.createExternalTexture()
        surfaceTexture = SurfaceTexture(textureId)
        surfaceTexture?.setOnFrameAvailableListener(this)

        val extractor = VideoExtractor(context, clip.uri)
        videoColorInfo = extractor.videoColorInfo()

        // Read video dimensions and rotation
        val format = extractor.videoFormat
        if (format == null) {
            android.util.Log.e("ClipRenderer", "Failed to prepare extractor for ${clip.uri}")
            videoWidth = 1280
            videoHeight = 720
            rotation = 0
            extractor.release()
        } else {
            val w = format.getInteger(MediaFormat.KEY_WIDTH)
            val h = format.getInteger(MediaFormat.KEY_HEIGHT)
            rotation = if (format.containsKey(MediaFormat.KEY_ROTATION) == true) {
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
        }

        player = ExoPlayer.Builder(context).build().apply {
            setVideoSurface(Surface(surfaceTexture))
            setMediaItem(MediaItem.fromUri(clip.uri))
            repeatMode = if (isMasterAudio) Player.REPEAT_MODE_OFF else Player.REPEAT_MODE_ALL
            playWhenReady = false
            volume = if (isMasterAudio) 1.0f else 0.0f
            prepare()
        }
        playerLooper = player?.applicationLooper

        oesRenderer.setup()
    }

    /**
     * Maps a timeline position onto this clip when it loops, counting from [loopOriginMs] so the
     * clip starts at its beginning where it becomes visible, as in the export; unknown duration
     * leaves the position untouched.
     */
    private fun loopedPositionMs(positionMs: Long): Long {
        val durationMs = lastDurationMs
        if (!loops || durationMs <= 0) return positionMs
        return Math.floorMod(positionMs - loopOriginMs(), durationMs)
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

    suspend fun flushAndStartPlayback(targetTimeUs: Long) {
        activePausedTargetUs = Long.MIN_VALUE
        activePreviewTargetUs = Long.MIN_VALUE
        runOnPlayerThreadSuspend {
            player?.seekTo(loopedPositionMs(targetTimeUs / 1000))
            player?.playWhenReady = true
        }
    }

    /**
     * [texScaleX]/[texScaleY] is the visible share of the frame on each axis. Below 1 the
     * frame is centre-cropped, which lets a region be filled without distorting the video.
     */
    internal fun render(
        modelMatrix: FloatArray,
        intent: RenderIntent,
        texScaleX: Float = 1f,
        texScaleY: Float = 1f,
    ) {
        val playerRef = player ?: return
        lastPositionMs = playerRef.currentPosition
        lastDurationMs = playerRef.duration

        when (intent) {
            RenderIntent.PlayForward -> {
                activePausedTargetUs = Long.MIN_VALUE
                activePreviewTargetUs = Long.MIN_VALUE
            }
            is RenderIntent.ShowFrame -> {
                if (activePausedTargetUs != intent.positionUs) {
                    activePausedTargetUs = intent.positionUs
                    playerRef.pause()
                    playerRef.seekTo(loopedPositionMs(intent.positionUs / 1000))
                }
            }
            is RenderIntent.ShowPreview -> {
                activePausedTargetUs = Long.MIN_VALUE
                if (activePreviewTargetUs != intent.positionUs || activePreviewVersion != intent.requestVersion) {
                    activePreviewTargetUs = intent.positionUs
                    activePreviewVersion = intent.requestVersion
                    playerRef.pause()
                    playerRef.seekTo(loopedPositionMs(intent.positionUs / 1000))
                }
            }
        }

        surfaceTexture?.let { texture: SurfaceTexture ->
            surfaceLatch.latch(
                surfaceTexture = AndroidSurfaceTextureAdapter(texture),
                allowRecoveryWithoutCallback = true,
                transformMatrix = stMatrix,
            )
        }

        val drawStMatrix = if (texScaleX < 1f || texScaleY < 1f) {
            android.opengl.Matrix.setIdentityM(cropMatrix, 0)
            android.opengl.Matrix.translateM(cropMatrix, 0, 0.5f, 0.5f, 0f)
            android.opengl.Matrix.scaleM(cropMatrix, 0, texScaleX, texScaleY, 1f)
            android.opengl.Matrix.translateM(cropMatrix, 0, -0.5f, -0.5f, 0f)
            android.opengl.Matrix.multiplyMM(croppedStMatrix, 0, stMatrix, 0, cropMatrix, 0)
            croppedStMatrix
        } else {
            stMatrix
        }
        oesRenderer.draw(textureId, drawStMatrix, modelMatrix, videoColorInfo)
    }

    suspend fun seekTo(positionUs: Long) {
        runOnPlayerThreadSuspend {
            player?.seekTo(loopedPositionMs(positionUs / 1000))
        }
        lastPresentedPreviewRequestVersion = Long.MIN_VALUE
        activePausedTargetUs = Long.MIN_VALUE
        activePreviewTargetUs = Long.MIN_VALUE
        activePreviewVersion = Long.MIN_VALUE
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
