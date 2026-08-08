package com.example.clipstack.core.renderer

import com.example.clipstack.domain.editor.PlaybackDiagnostics
import com.example.clipstack.domain.editor.PlaybackState

internal object PlaybackStatePublisher {
    fun diagnostics(
        runtimeState: PlaybackRuntimeState,
        previewFrameState: PreviewFrameState,
    ): PlaybackDiagnostics = PlaybackDiagnostics(
        engineState = runtimeState.engineState::class.simpleName ?: "Unknown",
        isPlaying = runtimeState.isPlaying,
        audioStarted = runtimeState.audioStarted,
        trimModeActive = runtimeState.trimModeActive,
        trimLoopPlayback = runtimeState.trimLoopPlayback,
        requestedPositionMs = runtimeState.requestedPositionMs,
        previewRequestVersion = runtimeState.previewRequestVersion,
        lastResolvedFrameUs = previewFrameState.lastResolvedFrameUs,
        lastPresentedTimestampNs = previewFrameState.lastPresentedTimestampNs,
        surfaceAttached = runtimeState.engineState !is PlaybackEngineState.SurfaceDetached,
    )

    fun playback(
        runtimeState: PlaybackRuntimeState,
        trimSnapshot: TrimStateSnapshot,
        currentPositionMs: Long,
        durationMs: Long,
        hasGameplay: Boolean,
        hasSubtitles: Boolean,
        aspectRatio: Float,
    ): PlaybackState = PlaybackState(
        isPlaying = runtimeState.isPlaying,
        currentTimeMs = currentPositionMs,
        durationMs = durationMs,
        hasGameplay = hasGameplay,
        hasSubtitles = hasSubtitles,
        aspectRatio = aspectRatio,
        mainTrimStart = trimSnapshot.draftStartFrac,
        mainTrimEnd = trimSnapshot.draftEndFrac,
        trimActiveHandle = trimSnapshot.activeHandle?.name,
        isTrimLooping = runtimeState.trimLoopPlayback,
    )
}
