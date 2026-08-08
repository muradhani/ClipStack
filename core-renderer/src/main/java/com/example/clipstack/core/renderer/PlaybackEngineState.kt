package com.example.clipstack.core.renderer

internal sealed interface PlaybackEngineState {
    data class SurfaceDetached(
        val lastKnownPositionMs: Long,
        val previewRequestVersion: Long,
        val anchorToStart: Boolean,
    ) : PlaybackEngineState

    data class PausedFrame(
        val positionMs: Long,
        val previewRequestVersion: Long,
        val anchorToStart: Boolean,
    ) : PlaybackEngineState

    data class Playing(
        val startPositionMs: Long,
    ) : PlaybackEngineState

    data class Scrubbing(
        val targetPositionMs: Long,
        val previewRequestVersion: Long,
        val anchorToStart: Boolean,
    ) : PlaybackEngineState
}
