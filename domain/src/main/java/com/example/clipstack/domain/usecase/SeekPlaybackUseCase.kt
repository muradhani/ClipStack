package com.example.clipstack.domain.usecase

import com.example.clipstack.domain.editor.PlaybackController

/**
 * Seeks the playback position forward, backward, or to an absolute position.
 *
 * Automatically chooses [PlaybackController.playFrom] vs [PlaybackController.seekTo]
 * depending on whether playback is active.
 */
class SeekPlaybackUseCase(private val controller: PlaybackController) {

    fun skipBack(currentTimeMs: Long, isPlaying: Boolean, stepMs: Long = 5_000L) {
        val newPos = (currentTimeMs - stepMs).coerceAtLeast(0L)
        if (isPlaying) controller.playFrom(newPos) else controller.seekTo(newPos)
    }

    fun skipForward(
        currentTimeMs: Long,
        durationMs: Long,
        isPlaying: Boolean,
        stepMs: Long = 5_000L,
    ) {
        val newPos = (currentTimeMs + stepMs).coerceAtMost(durationMs)
        if (isPlaying) controller.playFrom(newPos) else controller.seekTo(newPos)
    }

    fun seekTo(positionMs: Long) {
        controller.seekTo(positionMs)
    }
}
