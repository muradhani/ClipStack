package com.example.clipstack.domain.usecase

import com.example.clipstack.domain.editor.PlaybackController

class SetTrimModeUseCase(
    private val controller: PlaybackController,
) {
    fun enter() {
        controller.enterTrimMode()
    }

    fun exit() {
        controller.exitTrimMode()
    }

    fun apply() {
        controller.applyTrimPreview()
    }

    fun setEnabled(enabled: Boolean, currentTimeMs: Long) {
        if (enabled) {
            enter()
        } else {
            exit()
        }
    }
}
