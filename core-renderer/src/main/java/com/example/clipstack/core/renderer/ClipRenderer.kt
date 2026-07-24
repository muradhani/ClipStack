package com.example.clipstack.core.renderer

import android.content.Context
import android.graphics.SurfaceTexture
import android.media.MediaFormat
import android.opengl.GLES30
import android.view.Surface
import com.example.clipstack.core.media.VideoExtractor
import com.example.clipstack.core.opengl.TextureUtils
import com.example.clipstack.domain.VideoClip

/**
 * Orchestrates decoding and rendering of a single video clip.
 * Decoding runs on a background thread; the GL thread only draws the latest frame.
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

    var videoWidth = 0
        private set
    var videoHeight = 0
        private set
    private var rotation = 0

    @Volatile
    private var frameAvailable = false

    fun prepare() {
        textureId = TextureUtils.createExternalTexture()
        surfaceTexture = SurfaceTexture(textureId)
        surfaceTexture?.setOnFrameAvailableListener(this)

        val extractor = VideoExtractor(context, clip.uri)

        // Read video dimensions and rotation
        val format = extractor.videoFormat
        val w = format?.getInteger(MediaFormat.KEY_WIDTH) ?: 0
        val h = format?.getInteger(MediaFormat.KEY_HEIGHT) ?: 0
        rotation = try {
            if (format?.containsKey(MediaFormat.KEY_ROTATION) == true)
                format.getInteger(MediaFormat.KEY_ROTATION) else 0
        } catch (_: Exception) { 0 }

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
        frameAvailable = true
    }

    /**
     * Renders the latest available frame. Non-blocking on GL thread.
     * @param targetTimeUs audio clock in µs. Passed to decoder for pacing.
     */
    fun render(modelMatrix: FloatArray, targetTimeUs: Long = -1L): Long {
        // Tell the decoder what time to decode up to
        decoder?.setTargetTime(targetTimeUs)

        // Refine dimensions from codec output (more reliable than extractor)
        decoder?.let { d ->
            if (d.outputWidth > 0 && videoWidth == 0) {
                applyOutputDimensions(d.outputWidth, d.outputHeight)
            }
        }

        // Grab the latest decoded frame (non-blocking)
        if (frameAvailable) {
            surfaceTexture?.updateTexImage()
            surfaceTexture?.getTransformMatrix(stMatrix)
            frameAvailable = false
        }

        oesRenderer.draw(textureId, stMatrix, modelMatrix)
        return decoder?.lastPtsUs ?: -1L
    }

    private fun applyOutputDimensions(ow: Int, oh: Int) {
        if (rotation == 90 || rotation == 270) {
            videoWidth = oh; videoHeight = ow
        } else {
            videoWidth = ow; videoHeight = oh
        }
    }

    fun seekTo(positionUs: Long) {
        decoder?.seekTo(positionUs)
        // Tell decoder to decode at least one frame at the seek position
        decoder?.setTargetTime(positionUs)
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
