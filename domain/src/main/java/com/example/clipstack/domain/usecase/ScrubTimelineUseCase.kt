package com.example.clipstack.domain.usecase

import com.example.clipstack.domain.editor.PlaybackController

/**
 * Manages a single progress-bar scrub gesture lifecycle:
 * start → update(s) → end.
 *
 * Pauses playback on start and optionally resumes on end,
 * keeping the engine in sync with the user's finger.
 */
class ScrubTimelineUseCase(private val controller: PlaybackController) {

    data class ScrubPosition(val positionMs: Long, val progress: Float)

    private var wasPlaying = false

    /** Call on pointer-down. Pauses the engine if it was playing. */
    fun onStart(isCurrentlyPlaying: Boolean) {
        wasPlaying = isCurrentlyPlaying
        if (isCurrentlyPlaying) controller.pause()
    }

    /** Call on every drag move. Returns the clamped position. */
    fun onUpdate(fraction: Float, durationMs: Long): ScrubPosition {
        val clamped = fraction.coerceIn(0f, 1f)
        val positionMs = (clamped * durationMs).toLong()
        // Video-only seek during active dragging for performance
        controller.seekTo(positionMs, videoOnly = true)
        return ScrubPosition(positionMs, clamped)
    }

    /**
     * Call on pointer-up.
     * Returns `true` if playback was resumed, `false` if it stays paused.
     */
    fun onEnd(currentTimeMs: Long): Boolean {
        return if (wasPlaying) {
            controller.playFrom(currentTimeMs)
            true
        } else {
            // Final seek includes audio
            controller.seekTo(currentTimeMs, videoOnly = false)
            false
        }
    }
}
