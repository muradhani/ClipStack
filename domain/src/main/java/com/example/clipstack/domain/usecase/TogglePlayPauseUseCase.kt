package com.example.clipstack.domain.usecase

import com.example.clipstack.domain.editor.PlaybackController

/**
 * Toggles between play and pause.
 *
 * Returns the new `isPlaying` state so the caller can update its UI.
 */
class TogglePlayPauseUseCase(private val controller: PlaybackController) {

    operator fun invoke(isCurrentlyPlaying: Boolean): Boolean {
        if (isCurrentlyPlaying) controller.pause() else controller.play()
        return !isCurrentlyPlaying
    }
}
