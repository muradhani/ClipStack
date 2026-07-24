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
     * Renders a frame.
     * @param advanceFrame if true, decodes the next frame; if false, redraws the last frame.
     */
    fun render(modelMatrix: FloatArray, advanceFrame: Boolean = true): Long {
        val timestamp = if (advanceFrame) {
            decoder?.decodeFrame() ?: -1L
        } else -1L

        if (frameAvailable) {
            surfaceTexture?.updateTexImage()
            surfaceTexture?.getTransformMatrix(stMatrix)
            frameAvailable = false
        }

        oesRenderer.draw(textureId, stMatrix, modelMatrix)
        return timestamp
    }

    fun seekTo(positionUs: Long) {
        decoder?.seekTo(positionUs)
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
