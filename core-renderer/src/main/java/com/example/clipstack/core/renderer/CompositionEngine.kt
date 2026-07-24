package com.example.clipstack.core.renderer

import android.content.Context
import android.net.Uri
import android.opengl.GLES30
import android.opengl.Matrix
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
        // Default behavior for simplicity: load as main video
        updateTimeline(timeline.copy(mainVideo = VideoClip(UUID.randomUUID().toString(), uri, 0, 0, 0)))
    }

    fun addGameplayVideo(uri: Uri) {
        updateTimeline(timeline.copy(gameplayVideo = VideoClip(UUID.randomUUID().toString(), uri, 0, 0, 0)))
    }

    fun setLayout(layout: LayoutType) {
        updateTimeline(timeline.copy(layout = layout))
    }

    private fun updateTimeline(newTimeline: Timeline) {
        this.timeline = newTimeline
        
        runOnGLThread {
            // Setup Main Renderer if needed
            timeline.mainVideo?.let { clip ->
                if (mainRenderer == null) {
                    mainRenderer = ClipRenderer(context, clip)
                    mainRenderer?.prepare()
                }
            } ?: run {
                mainRenderer?.release()
                mainRenderer = null
            }

            // Setup Gameplay Renderer if needed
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
    }

    override fun onSurfaceCreated() {
        subtitleRenderer.setup()
    }

    override fun onSurfaceChanged(width: Int, height: Int) {
        GLES30.glViewport(0, 0, width, height)
    }

    override fun onDrawFrame() {
        GLES30.glClearColor(0f, 0f, 0f, 1.0f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)

        calculateMatrices()

        mainRenderer?.render(mainMatrix)
        gameplayRenderer?.render(gameplayMatrix)

        // Render subtitles with Alpha Blending
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        
        subtitleRenderer.render(timeline.subtitles, width, height)
        
        GLES30.glDisable(GLES30.GL_BLEND)
    }

    private fun calculateMatrices() {
        Matrix.setIdentityM(mainMatrix, 0)
        Matrix.setIdentityM(gameplayMatrix, 0)

        when (timeline.layout) {
            LayoutType.FULL_SCREEN -> {
                // Main video takes full screen, gameplay hidden or small?
                // For now, main full.
            }
            LayoutType.TOP_BOTTOM -> {
                // Main top half, Gameplay bottom half
                // OpenGL coords are -1 to 1.
                // Scale Y by 0.5, Translate Y by 0.5 for top, -0.5 for bottom.
                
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
                // Main full background
                // Gameplay small in corner
                Matrix.translateM(gameplayMatrix, 0, 0.6f, -0.6f, 0f)
                Matrix.scaleM(gameplayMatrix, 0, 0.3f, 0.3f, 1f)
            }
        }
    }

    override fun onSurfaceDestroyed() {
        mainRenderer?.release()
        gameplayRenderer?.release()
        subtitleRenderer.release()
        mainRenderer = null
        gameplayRenderer = null
    }

    override fun release() {
        super.release()
    }
}
