package com.example.clipstack.domain

import android.graphics.Color

/**
 * Represents a single subtitle entry.
 */
data class Subtitle(
    val id: String,
    val text: String,
    val startTimeMs: Long,
    val endTimeMs: Long,
    val color: Int = Color.WHITE,
    val strokeColor: Int = Color.BLACK,
    val shadowColor: Int = Color.TRANSPARENT,
    val fontSize: Float = 48f,
    val positionX: Float = 0.5f, // 0 is left, 1 is right
    val positionY: Float = 0.8f, // 0 is top, 1 is bottom
    val widthFraction: Float = 0.8f,
    val heightFraction: Float = 0.15f
)
