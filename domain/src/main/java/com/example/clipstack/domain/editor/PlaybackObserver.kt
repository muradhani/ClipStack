package com.example.clipstack.domain.editor

import kotlinx.coroutines.flow.StateFlow

interface PlaybackObserver {
    val playbackState: StateFlow<PlaybackState>
}
