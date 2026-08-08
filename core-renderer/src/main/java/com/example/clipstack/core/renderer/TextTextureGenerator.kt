package com.example.clipstack.core.renderer

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.opengl.GLES30
import android.opengl.GLUtils
import com.example.clipstack.domain.Subtitle

/**
 * Generates OpenGL textures from text using Android Canvas.
 */
class TextTextureGenerator {

    /**
     * Generates a Bitmap containing the rendered subtitle.
     */
    fun generateBitmap(subtitle: Subtitle): Bitmap {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = subtitle.fontSize
            color = subtitle.color
            typeface = Typeface.DEFAULT_BOLD
            isSubpixelText = true
        }

        val strokeWidth = subtitle.fontSize * 0.1f
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = subtitle.fontSize
            color = subtitle.strokeColor
            style = Paint.Style.STROKE
            this.strokeWidth = strokeWidth
            typeface = Typeface.DEFAULT_BOLD
            isSubpixelText = true
        }

        // Measure precisely including the stroke
        val bounds = android.graphics.Rect()
        strokePaint.getTextBounds(subtitle.text, 0, subtitle.text.length, bounds)
        
        // Use a 4px buffer to prevent anti-aliasing trim at the edges
        val width = bounds.width() + 4
        val height = bounds.height() + 4

        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(android.graphics.Color.TRANSPARENT)
        val canvas = Canvas(bitmap)

        // Draw so the ink is exactly centered with a 2px safety buffer
        val x = -bounds.left.toFloat() + 2f
        val y = -bounds.top.toFloat() + 2f
        
        canvas.drawText(subtitle.text, x, y, strokePaint)
        canvas.drawText(subtitle.text, x, y, paint)

        return bitmap
    }

    /**
     * Uploads a bitmap to a standard GL_TEXTURE_2D.
     */
    fun uploadToTexture(bitmap: Bitmap): Int {
        val textures = IntArray(1)
        GLES30.glGenTextures(1, textures, 0)
        val textureId = textures[0]

        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textureId)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)

        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bitmap, 0)

        return textureId
    }
}
