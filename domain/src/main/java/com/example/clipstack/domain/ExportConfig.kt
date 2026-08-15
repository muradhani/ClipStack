package com.example.clipstack.domain

import android.net.Uri

data class ExportConfig(
    val width: Int,
    val height: Int,
    val fps: Int,
    val bitRate: Int,
    val timeline: Timeline,
    val mainVideoUri: Uri,
    val musicUri: Uri? = null,
    val mainVolume: Float = 1.0f,
    val gameplayVolume: Float = 1.0f,
    val musicVolume: Float = 0.5f,
    val trimStartFrac: Float = 0f,
    val trimEndFrac: Float = 1f,
    val useHardwareAcceleration: Boolean = true,
    val isPro: Boolean = false
)
