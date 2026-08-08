package com.example.clipstack.feature.editor

import com.example.clipstack.domain.editor.PlaybackController
import com.example.clipstack.domain.editor.PlaybackObserver

class PlaybackStateSource(controller: PlaybackController) {
    val observer: PlaybackObserver? = controller as? PlaybackObserver
}
