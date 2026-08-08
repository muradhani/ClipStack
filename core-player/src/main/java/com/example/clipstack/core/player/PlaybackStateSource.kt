package com.example.clipstack.core.player

import com.example.clipstack.domain.editor.PlaybackObserver
import com.example.clipstack.domain.editor.PlaybackState
import com.example.clipstack.domain.editor.PlaybackController

class PlaybackStateSource(
    private val controller: PlaybackController,
) {
    val observer: PlaybackObserver? = controller as? PlaybackObserver

    fun snapshot(): PlaybackState = PlaybackState(
        isPlaying = controller.isPlaying(),
        currentTimeMs = controller.getCurrentPositionMs(),
        durationMs = controller.getDurationMs().coerceAtLeast(0L),
        hasGameplay = controller.hasGameplayVideo(),
        hasSubtitles = controller.hasSubtitles(),
    )
}
