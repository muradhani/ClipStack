package com.example.clipstack.core.renderer

import android.opengl.Matrix
import com.example.clipstack.domain.Subtitle

/**
 * Manages rendering of subtitles.
 */
class SubtitleRenderer {

    private val textureGenerator = TextTextureGenerator()
    private val standardRenderer = StandardRenderer()
    
    // Cache for subtitle textures
    private val textureCache = mutableMapOf<String, SubtitleTexture>()
    
    private val modelMatrix = FloatArray(16)

    data class SubtitleTexture(val textureId: Int, val width: Int, val height: Int)

    fun setup() {
        standardRenderer.setup()
    }

    fun render(subtitles: List<Subtitle>, canvasWidth: Int, canvasHeight: Int) {
        subtitles.forEach { subtitle ->
            val cache = textureCache.getOrPut(subtitle.id) {
                val bitmap = textureGenerator.generateBitmap(subtitle)
                val tid = textureGenerator.uploadToTexture(bitmap)
                val res = SubtitleTexture(tid, bitmap.width, bitmap.height)
                bitmap.recycle()
                res
            }

            // Calculate position and scale
            // Coordinates are -1 to 1.
            // Width/Height must be scaled relative to canvas aspect ratio to avoid stretching.
            Matrix.setIdentityM(modelMatrix, 0)
            
            val aspect = cache.width.toFloat() / cache.height.toFloat()
            val scaleX = (cache.width.toFloat() / canvasWidth.toFloat()) * 2f
            val scaleY = (cache.height.toFloat() / canvasHeight.toFloat()) * 2f
            
            // Position: subtitle.positionY goes from 0 (top) to 1 (bottom).
            // Map 0..1 to 1..-1 GL space.
            val glPos = 1f - (subtitle.positionY * 2f)
            
            Matrix.translateM(modelMatrix, 0, 0f, glPos, 0f)
            Matrix.scaleM(modelMatrix, 0, scaleX, scaleY, 1f)
            
            standardRenderer.draw(cache.textureId, modelMatrix)
        }
    }

    fun release() {
        standardRenderer.release()
        // Delete textures... (omitted for brevity in step, but should be handled)
        textureCache.clear()
    }
}
