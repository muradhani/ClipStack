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
    // Visible range of the gameplay and subtitle tracks, as fractions of the main video.
    val gameplayStartFrac: Float = 0f,
    val gameplayEndFrac: Float = 1f,
    val subtitleStartFrac: Float = 0f,
    val subtitleEndFrac: Float = 1f,
    val useHardwareAcceleration: Boolean = true,
    /** Encode as HEVC (smaller files) when the device has an encoder; otherwise H.264. */
    val useHevc: Boolean = false,
    val isPro: Boolean = false
)
