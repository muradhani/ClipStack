package com.example.clipstack.domain.usecase

import com.example.clipstack.domain.editor.PlaybackController

/**
 * Seeks the playback position forward, backward, or to an absolute position.
 *
 * Automatically chooses [PlaybackController.playFrom] vs [PlaybackController.seekTo]
 * depending on whether playback is active.
 */
class SeekPlaybackUseCase(private val controller: PlaybackController) {

    private fun seekWithPlayState(positionMs: Long, isPlaying: Boolean) {
        if (isPlaying) controller.playFrom(positionMs) else controller.seekTo(positionMs)
    }

    fun skipBack(currentTimeMs: Long, isPlaying: Boolean, stepMs: Long = 5_000L) {
        val newPos = (currentTimeMs - stepMs).coerceAtLeast(0L)
        seekWithPlayState(newPos, isPlaying)
    }

    fun skipForward(
        currentTimeMs: Long,
        durationMs: Long,
        isPlaying: Boolean,
        stepMs: Long = 5_000L,
    ) {
        val newPos = (currentTimeMs + stepMs).coerceAtMost(durationMs)
        seekWithPlayState(newPos, isPlaying)
    }

    fun seekTo(positionMs: Long) {
        controller.seekTo(positionMs)
    }
}
