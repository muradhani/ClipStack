package com.example.clipstack.core.renderer

import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.GLES30
import android.view.Surface
import com.example.clipstack.core.media.VideoExtractor
import com.example.clipstack.core.opengl.TextureUtils
import com.example.clipstack.domain.VideoClip

/**
 * Orchestrates decoding and rendering of a single video clip.
 */
class ClipRenderer(
    private val context: Context,
    private val clip: VideoClip
) : SurfaceTexture.OnFrameAvailableListener {

    private var surfaceTexture: SurfaceTexture? = null
    private var decoder: VideoDecoder? = null
    private val oesRenderer = OesRenderer()
    private var textureId: Int = 0
    private val stMatrix = FloatArray(16)
    
    @Volatile
    private var frameAvailable = false

    fun prepare() {
        textureId = TextureUtils.createExternalTexture()
        surfaceTexture = SurfaceTexture(textureId)
        surfaceTexture?.setOnFrameAvailableListener(this)

        val extractor = VideoExtractor(context, clip.uri)
        decoder = VideoDecoder(extractor, Surface(surfaceTexture))
        decoder?.start()

        oesRenderer.setup()
    }

    override fun onFrameAvailable(st: SurfaceTexture?) {
        frameAvailable = true
    }

    /**
     * Renders a frame. Returns the timestamp of the rendered frame in microseconds, or -1 if none.
     */
    fun render(modelMatrix: FloatArray): Long {
        // Step 1: Decode a frame if needed
        val timestamp = decoder?.decodeFrame() ?: -1L

        // Step 2: Update texture if frame available
        if (frameAvailable) {
            surfaceTexture?.updateTexImage()
            surfaceTexture?.getTransformMatrix(stMatrix)
            frameAvailable = false
        }

        // Step 3: Draw
        oesRenderer.draw(textureId, stMatrix, modelMatrix)
        
        return timestamp
    }

    fun release() {
        decoder?.release()
        surfaceTexture?.release()
        oesRenderer.release()
        if (textureId != 0) {
            GLES30.glDeleteTextures(1, intArrayOf(textureId), 0)
            textureId = 0
        }
    }
}
