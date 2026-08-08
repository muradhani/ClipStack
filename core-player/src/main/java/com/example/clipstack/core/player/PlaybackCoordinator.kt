package com.example.clipstack.core.player

import com.example.clipstack.domain.editor.PlaybackController

/**
 * Centralizes app-level playback command policy so callers do not decide
 * between play, playFrom, seekTo, and reset behavior independently.
 */
class PlaybackCoordinator(
    private val controller: PlaybackController,
) {

    fun togglePlayPause(isCurrentlyPlaying: Boolean): Boolean {
        if (isCurrentlyPlaying) {
            controller.pause()
            return false
        }

        controller.play()
        return true
    }

    fun skipBack(currentTimeMs: Long, isPlaying: Boolean, stepMs: Long = DEFAULT_SKIP_MS) {
        val newPos = (currentTimeMs - stepMs).coerceAtLeast(0L)
        moveTo(newPos, isPlaying)
    }

    fun skipForward(
        currentTimeMs: Long,
        durationMs: Long,
        isPlaying: Boolean,
        stepMs: Long = DEFAULT_SKIP_MS,
    ) {
        val newPos = (currentTimeMs + stepMs).coerceAtMost(durationMs)
        moveTo(newPos, isPlaying)
    }

    fun moveTo(positionMs: Long, shouldResume: Boolean) {
        if (shouldResume) controller.playFrom(positionMs) else controller.seekTo(positionMs)
    }

    fun seek(positionMs: Long) {
        controller.seekTo(positionMs)
    }

    fun stopAndReset() {
        controller.pause()
        controller.seekTo(0L)
    }

    companion object {
        private const val DEFAULT_SKIP_MS = 5_000L
    }
}
