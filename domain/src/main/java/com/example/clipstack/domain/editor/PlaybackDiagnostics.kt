package com.example.clipstack.domain.editor

data class PlaybackDiagnostics(
    val engineState: String = "SurfaceDetached",
    val isPlaying: Boolean = false,
    val audioStarted: Boolean = false,
    val trimModeActive: Boolean = false,
    val trimLoopPlayback: Boolean = false,
    val requestedPositionMs: Long = 0L,
    val previewRequestVersion: Long = 0L,
    val lastResolvedFrameUs: Long = Long.MIN_VALUE,
    val lastPresentedTimestampNs: Long = Long.MIN_VALUE,
    val surfaceAttached: Boolean = false,
)
