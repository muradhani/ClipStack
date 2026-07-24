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

    private var lastDecodedPtsUs = -1L
    private var initialFrameDecoded = false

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
    }

    override fun onFrameAvailable(st: SurfaceTexture?) {
        frameAvailable = true
    }

    /**
     * Renders a frame, pacing decoding with the target playback time.
     * @param targetTimeUs audio clock in µs. ≥0 = playing (decode to catch up), <0 = paused.
     */
    fun render(modelMatrix: FloatArray, targetTimeUs: Long = -1L): Long {
        // Decode the first frame so the preview isn't blank
        if (!initialFrameDecoded) {
            val pts = decoder?.decodeFrame() ?: -1L
            if (pts >= 0) {
                lastDecodedPtsUs = pts
                initialFrameDecoded = true
            }
            // Refine dimensions from the codec output format (more reliable than extractor)
            decoder?.let { d ->
                if (d.outputWidth > 0 && d.outputHeight > 0) {
                    val ow = d.outputWidth
                    val oh = d.outputHeight
                    // Apply rotation swap to output dims too
                    if (rotation == 90 || rotation == 270) {
                        videoWidth = oh; videoHeight = ow
                    } else {
                        videoWidth = ow; videoHeight = oh
                    }
                }
            }
        } else if (targetTimeUs >= 0 && lastDecodedPtsUs < targetTimeUs) {
            // Decode up to 3 frames per render to catch up, then stop
            var attempts = 0
            while (lastDecodedPtsUs < targetTimeUs && attempts < 3) {
                val pts = decoder?.decodeFrame() ?: break
                if (pts < 0) break
                lastDecodedPtsUs = pts
                attempts++
            }
        }

        if (frameAvailable) {
            surfaceTexture?.updateTexImage()
            surfaceTexture?.getTransformMatrix(stMatrix)
            frameAvailable = false
        }

        oesRenderer.draw(textureId, stMatrix, modelMatrix)
        return lastDecodedPtsUs
    }

    fun seekTo(positionUs: Long) {
        decoder?.seekTo(positionUs)
        lastDecodedPtsUs = -1L
        initialFrameDecoded = false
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
