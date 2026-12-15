package com.example.clipstack.core.renderer

import android.opengl.Matrix
import com.example.clipstack.domain.Subtitle

/**
 * Manages rendering of subtitles.
 */
class SubtitleRenderer {

    private val textureGenerator = TextTextureGenerator()
    private val standardRenderer = StandardRenderer()
    
    private val textureCache = mutableMapOf<String, SubtitleTexture>()

    data class SubtitleTexture(val textureId: Int, val width: Int, val height: Int)

    fun setup() {
        standardRenderer.setup()
    }

    fun render(subtitles: List<Subtitle>, canvasWidth: Int, canvasHeight: Int) {
        subtitles.forEach { subtitle ->
            // Optimization: Use a base font size for texture generation to avoid
            // freezing the UI during real-time scaling. The actual scaling is
            // handled by the GL model matrix.
            val cache = getSubtitleTexture(subtitle)

            val modelMatrix = FloatArray(16)
            Matrix.setIdentityM(modelMatrix, 0)
            
            // 1. Calculate natural scale (fraction of screen)
            // Base size is 128f. GL quad width is 2.0, so ScaleX = Fraction matches.
            val sizeFactor = sizeFactor(subtitle.fontSize, canvasHeight)
            var scaleX = (cache.width.toFloat() / canvasWidth.toFloat()) * sizeFactor
            var scaleY = (cache.height.toFloat() / canvasHeight.toFloat()) * sizeFactor
            
            // 2. Shrink to fit within user-specified boundaries
            if (scaleX > subtitle.widthFraction) {
                val ratio = subtitle.widthFraction / scaleX
                scaleX *= ratio
                scaleY *= ratio
            }
            if (scaleY > subtitle.heightFraction) {
                val ratio = subtitle.heightFraction / scaleY
                scaleX *= ratio
                scaleY *= ratio
            }
            
            // Position: subtitle.positionX/Y goes from 0 to 1.
            val glPosX = (subtitle.positionX * 2f) - 1f
            val glPosY = 1f - (subtitle.positionY * 2f)
            
            Matrix.translateM(modelMatrix, 0, glPosX, glPosY, 0f)
            Matrix.scaleM(modelMatrix, 0, scaleX, scaleY, 1f)
            
            standardRenderer.draw(cache.textureId, modelMatrix)
        }
    }

    private fun getSubtitleTexture(subtitle: Subtitle): SubtitleTexture {
        val cacheKey = "${subtitle.id}_${subtitle.text}"
        return textureCache.getOrPut(cacheKey) {
            // Generate at a high base size (128f) for better precision
            val baseSubtitle = subtitle.copy(fontSize = 128f)
            val bitmap = textureGenerator.generateBitmap(baseSubtitle)
            val tid = textureGenerator.uploadToTexture(bitmap)
            val res = SubtitleTexture(tid, bitmap.width, bitmap.height)
            bitmap.recycle()
            res
        }
    }

    companion object {
        /** Font sizes are defined for a 720px-high frame; the exporter scales them the same way. */
        const val REFERENCE_HEIGHT = 720f

        fun sizeFactor(fontSize: Float, canvasHeight: Int): Float =
            fontSize / 128f * (canvasHeight / REFERENCE_HEIGHT)
    }

    fun clearCache() {
        textureCache.values.forEach { 
            android.opengl.GLES30.glDeleteTextures(1, intArrayOf(it.textureId), 0)
        }
        textureCache.clear()
    }

    fun release() {
        standardRenderer.release()
        clearCache()
    }
}
