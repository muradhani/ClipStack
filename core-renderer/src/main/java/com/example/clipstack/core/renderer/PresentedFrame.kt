package com.example.clipstack.core.renderer

internal data class PresentedFrame(
    val ptsUs: Long,
    val timestampNs: Long,
    val previewRequestVersion: Long? = null,
    val isNewFrame: Boolean = false,
)
