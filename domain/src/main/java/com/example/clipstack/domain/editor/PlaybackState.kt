package com.example.clipstack.domain.editor

data class PlaybackState(
    val isPlaying: Boolean = false,
    val currentTimeMs: Long = 0L,
    val durationMs: Long = 0L,
    val hasGameplay: Boolean = false,
    /** Source of the gameplay clip and its own length (0 until known); it loops under the main video. */
    val gameplayUri: String? = null,
    val gameplayDurationMs: Long = 0L,
    val hasSubtitles: Boolean = false,
    val aspectRatio: Float = 9f / 16f,
    val mainTrimStart: Float = 0f,
    val mainTrimEnd: Float = 1f,
    val trimActiveHandle: String? = null,
    val isTrimLooping: Boolean = false,
)
