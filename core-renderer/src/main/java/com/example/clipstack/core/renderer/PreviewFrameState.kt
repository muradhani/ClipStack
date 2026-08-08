package com.example.clipstack.core.renderer

import com.example.clipstack.domain.editor.PreviewMode

internal data class PreviewFrameState(
    val mode: PreviewMode = PreviewMode.PAUSED,
    val requestedPositionMs: Long = 0L,
    val lastResolvedFrameUs: Long = Long.MIN_VALUE,
    val lastPresentedTimestampNs: Long = Long.MIN_VALUE,
    val requestVersion: Long = 0L,
    val anchorToStart: Boolean = true,
)
