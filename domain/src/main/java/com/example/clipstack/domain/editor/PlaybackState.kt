package com.example.clipstack.domain.editor

data class PlaybackState(
    val isPlaying: Boolean = false,
    val currentTimeMs: Long = 0L,
    val durationMs: Long = 0L,
    val hasGameplay: Boolean = false,
    val hasSubtitles: Boolean = false,
    val aspectRatio: Float = 9f / 16f,
    val mainTrimStart: Float = 0f,
    val mainTrimEnd: Float = 1f,
    val trimActiveHandle: String? = null,
    val isTrimLooping: Boolean = false,
)
