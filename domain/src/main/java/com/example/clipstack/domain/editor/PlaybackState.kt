package com.example.clipstack.domain.editor

data class PlaybackState(
    val isPlaying: Boolean = false,
    val currentTimeMs: Long = 0L,
    val durationMs: Long = 0L,
    val hasGameplay: Boolean = false,
    val hasSubtitles: Boolean = false,
) {
    val progress: Float
        get() = if (durationMs > 0) currentTimeMs.toFloat() / durationMs.toFloat() else 0f
}
