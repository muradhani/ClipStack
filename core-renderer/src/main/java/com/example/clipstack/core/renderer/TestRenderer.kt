package com.example.clipstack.core.renderer

import android.opengl.GLES30

/**
 * A simple renderer for testing the OpenGL pipeline.
 */
class TestRenderer : BaseRenderer() {

    private var colorAlpha = 0f

    override fun loadVideo(uri: android.net.Uri) {
        // Do nothing for test renderer
    }

    override fun reset() {
        colorAlpha = 0f
    }

    override fun onSurfaceCreated() {
        // Initialization if needed
    }

    override fun onSurfaceChanged(width: Int, height: Int) {
        GLES30.glViewport(0, 0, width, height)
    }

    override fun onDrawFrame() {
        // Clear with an animating color
        colorAlpha += 0.01f
        if (colorAlpha > 1.0f) colorAlpha = 0f

        GLES30.glClearColor(0.2f, 0.5f, 0.8f, 1.0f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
    }

    override fun onSurfaceDestroyed() {
        // Cleanup if needed
    }
}
