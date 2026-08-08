package com.example.clipstack.domain.editor

import kotlinx.coroutines.flow.StateFlow

interface PlaybackDiagnosticsObserver {
    val diagnosticsState: StateFlow<PlaybackDiagnostics>
}
