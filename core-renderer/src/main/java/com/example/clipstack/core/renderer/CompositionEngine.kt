package com.example.clipstack.core.renderer

import android.content.Context
import android.media.MediaPlayer
import android.net.Uri
import android.opengl.GLES30
import android.opengl.Matrix
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.example.clipstack.domain.LayoutType
import com.example.clipstack.domain.Subtitle
import com.example.clipstack.domain.Timeline
import com.example.clipstack.domain.VideoClip
import java.util.UUID

/**
 * Advanced engine that renders a multi-track timeline with custom layouts.
 */
class CompositionEngine(private val context: Context) : BaseRenderer() {

    private var timeline = Timeline()
    private var mainRenderer: ClipRenderer? = null
    private var gameplayRenderer: ClipRenderer? = null
    private val subtitleRenderer = SubtitleRenderer()

    @Volatile
    private var glReady = false

    @Volatile
    private var _isPlaying = false

    private var audioPlayer: MediaPlayer? = null
    private var mainVideoUri: Uri? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    private val identityMatrix = FloatArray(16).apply { Matrix.setIdentityM(this, 0) }
    private val mainMatrix = FloatArray(16)
    private val gameplayMatrix = FloatArray(16)

    fun addSubtitle(text: String) {
        val sub = Subtitle(
            id = UUID.randomUUID().toString(),
            text = text,
            startTimeMs = 0,
            endTimeMs = 100000,
            positionY = 0.75f
        )
        updateTimeline(timeline.copy(subtitles = timeline.subtitles + sub))
    }

    override fun loadVideo(uri: Uri) {
        mainVideoUri = uri
        updateTimeline(timeline.copy(mainVideo = VideoClip(UUID.randomUUID().toString(), uri, 0, 0, 0)))
        initAudioPlayer(uri)
    }

    fun addGameplayVideo(uri: Uri) {
        updateTimeline(timeline.copy(gameplayVideo = VideoClip(UUID.randomUUID().toString(), uri, 0, 0, 0)))
    }

    fun setLayout(layout: LayoutType) {
        updateTimeline(timeline.copy(layout = layout))
    }

    // ─── Playback Control ─────────────────────────────────────────

    override fun play() {
        _isPlaying = true
        try { audioPlayer?.start() } catch (e: Exception) { Log.w(TAG, "Audio start failed", e) }
    }

    override fun pause() {
        _isPlaying = false
        try { audioPlayer?.pause() } catch (e: Exception) { Log.w(TAG, "Audio pause failed", e) }
    }

    override fun seekTo(positionMs: Long) {
        try { audioPlayer?.seekTo(positionMs.toInt()) } catch (e: Exception) { Log.w(TAG, "Audio seek failed", e) }
        runOnGLThread {
            val posUs = positionMs * 1000
            mainRenderer?.seekTo(posUs)
            gameplayRenderer?.seekTo(posUs)
        }
    }

    override fun isPlaying(): Boolean = _isPlaying

    override fun getCurrentPositionMs(): Long = try {
        audioPlayer?.currentPosition?.toLong() ?: 0L
    } catch (e: Exception) { 0L }

    override fun getDurationMs(): Long = try {
        val d = audioPlayer?.duration?.toLong() ?: 0L
        if (d < 0) 0L else d
    } catch (e: Exception) { 0L }

    // ─── Audio ───────────────────────────────────────────────────

    private fun initAudioPlayer(uri: Uri) {
        mainHandler.post {
            try {
                audioPlayer?.release()
                audioPlayer = MediaPlayer().apply {
                    setDataSource(context, uri)
                    prepare()
                    setOnCompletionListener {
                        _isPlaying = false
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to init audio player", e)
            }
        }
    }

    // ─── Timeline & Rendering ────────────────────────────────────

    private fun updateTimeline(newTimeline: Timeline) {
        this.timeline = newTimeline
        if (glReady) {
            runOnGLThread { prepareRenderers() }
        }
    }

    private fun prepareRenderers() {
        timeline.mainVideo?.let { clip ->
            if (mainRenderer == null) {
                mainRenderer = ClipRenderer(context, clip)
                mainRenderer?.prepare()
            }
        } ?: run {
            mainRenderer?.release()
            mainRenderer = null
        }

        timeline.gameplayVideo?.let { clip ->
            if (gameplayRenderer == null) {
                gameplayRenderer = ClipRenderer(context, clip)
                gameplayRenderer?.prepare()
            }
        } ?: run {
            gameplayRenderer?.release()
            gameplayRenderer = null
        }
    }

    override fun onSurfaceCreated() {
        glReady = true
        subtitleRenderer.setup()
        prepareRenderers()
    }

    override fun onSurfaceChanged(width: Int, height: Int) {
        GLES30.glViewport(0, 0, width, height)
    }

    override fun onDrawFrame() {
        GLES30.glClearColor(0f, 0f, 0f, 1.0f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)

        calculateMatrices()

        mainRenderer?.render(mainMatrix, _isPlaying)
        gameplayRenderer?.render(gameplayMatrix, _isPlaying)

        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        subtitleRenderer.render(timeline.subtitles, width, height)
        GLES30.glDisable(GLES30.GL_BLEND)
    }

    private fun calculateMatrices() {
        Matrix.setIdentityM(mainMatrix, 0)
        Matrix.setIdentityM(gameplayMatrix, 0)

        when (timeline.layout) {
            LayoutType.FULL_SCREEN -> { /* main full */ }
            LayoutType.TOP_BOTTOM -> {
                Matrix.translateM(mainMatrix, 0, 0f, 0.5f, 0f)
                Matrix.scaleM(mainMatrix, 0, 1f, 0.5f, 1f)
                Matrix.translateM(gameplayMatrix, 0, 0f, -0.5f, 0f)
                Matrix.scaleM(gameplayMatrix, 0, 1f, 0.5f, 1f)
            }
            LayoutType.LEFT_RIGHT -> {
                Matrix.translateM(mainMatrix, 0, -0.5f, 0f, 0f)
                Matrix.scaleM(mainMatrix, 0, 0.5f, 1f, 1f)
                Matrix.translateM(gameplayMatrix, 0, 0.5f, 0f, 0f)
                Matrix.scaleM(gameplayMatrix, 0, 0.5f, 1f, 1f)
            }
            LayoutType.PICTURE_IN_PICTURE -> {
                Matrix.translateM(gameplayMatrix, 0, 0.6f, -0.6f, 0f)
                Matrix.scaleM(gameplayMatrix, 0, 0.3f, 0.3f, 1f)
            }
        }
    }

    override fun onSurfaceDestroyed() {
        glReady = false
        mainRenderer?.release()
        gameplayRenderer?.release()
        subtitleRenderer.release()
        mainRenderer = null
        gameplayRenderer = null
    }

    override fun release() {
        mainHandler.post {
            audioPlayer?.release()
            audioPlayer = null
        }
        super.release()
    }

    companion object {
        private const val TAG = "CompositionEngine"
    }
}
