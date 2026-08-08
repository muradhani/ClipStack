package com.example.clipstack.core.renderer

import com.example.clipstack.domain.editor.PreviewMode

internal data class PlaybackRuntimeState(
    val engineState: PlaybackEngineState = PlaybackEngineState.SurfaceDetached(
        lastKnownPositionMs = 0L,
        previewRequestVersion = 0L,
        anchorToStart = true,
    ),
    val previewMode: PreviewMode = PreviewMode.PAUSED,
    val requestedPositionMs: Long = 0L,
    val previewRequestVersion: Long = 0L,
    val anchorToStart: Boolean = true,
    val isPlaying: Boolean = false,
    val audioStarted: Boolean = false,
    val trimModeActive: Boolean = false,
    val trimLoopPlayback: Boolean = false,
)

internal sealed interface PlaybackRuntimeEvent {
    data class SurfaceAttached(val positionMs: Long) : PlaybackRuntimeEvent
    data class SurfaceDetached(val positionMs: Long) : PlaybackRuntimeEvent
    data class Play(val positionMs: Long) : PlaybackRuntimeEvent
    data class Pause(val positionMs: Long) : PlaybackRuntimeEvent
    data class Seek(val positionMs: Long, val isPlaying: Boolean) : PlaybackRuntimeEvent
    data class Scrub(val positionMs: Long, val anchorToStart: Boolean) : PlaybackRuntimeEvent
    data class EnterTrim(val positionMs: Long) : PlaybackRuntimeEvent
    data object ExitTrim : PlaybackRuntimeEvent
    data class ApplyTrim(val positionMs: Long) : PlaybackRuntimeEvent
    data class TrimLoopRestart(val positionMs: Long) : PlaybackRuntimeEvent
    data class StopAt(val positionMs: Long) : PlaybackRuntimeEvent
    data object AudioStarted : PlaybackRuntimeEvent
}

internal class PlaybackTransitionReducer {
    fun reduce(
        current: PlaybackRuntimeState,
        event: PlaybackRuntimeEvent,
    ): PlaybackRuntimeState {
        return when (event) {
            is PlaybackRuntimeEvent.SurfaceAttached -> current.copy(
                engineState = PlaybackEngineState.PausedFrame(
                    positionMs = event.positionMs,
                    previewRequestVersion = current.previewRequestVersion,
                    anchorToStart = current.anchorToStart,
                ),
            )
            is PlaybackRuntimeEvent.SurfaceDetached -> current.copy(
                engineState = PlaybackEngineState.SurfaceDetached(
                    lastKnownPositionMs = event.positionMs,
                    previewRequestVersion = current.previewRequestVersion,
                    anchorToStart = current.anchorToStart,
                ),
            )
            is PlaybackRuntimeEvent.Play -> current.copy(
                engineState = PlaybackEngineState.Playing(startPositionMs = event.positionMs),
                previewMode = PreviewMode.PLAYING,
                requestedPositionMs = event.positionMs,
                previewRequestVersion = current.previewRequestVersion + 1L,
                anchorToStart = true,
                isPlaying = true,
                audioStarted = false,
            )
            is PlaybackRuntimeEvent.Pause -> current.copy(
                engineState = PlaybackEngineState.PausedFrame(
                    positionMs = event.positionMs,
                    previewRequestVersion = current.previewRequestVersion + 1L,
                    anchorToStart = current.anchorToStart,
                ),
                previewMode = PreviewMode.PAUSED,
                requestedPositionMs = event.positionMs,
                previewRequestVersion = current.previewRequestVersion + 1L,
                isPlaying = false,
                audioStarted = false,
                trimLoopPlayback = false,
            )
            is PlaybackRuntimeEvent.Seek -> current.copy(
                engineState = if (event.isPlaying) {
                    PlaybackEngineState.Playing(startPositionMs = event.positionMs)
                } else {
                    PlaybackEngineState.PausedFrame(
                        positionMs = event.positionMs,
                        previewRequestVersion = current.previewRequestVersion + 1L,
                        anchorToStart = true,
                    )
                },
                previewMode = if (event.isPlaying) PreviewMode.PLAYING else PreviewMode.PAUSED,
                requestedPositionMs = event.positionMs,
                previewRequestVersion = current.previewRequestVersion + 1L,
                anchorToStart = true,
            )
            is PlaybackRuntimeEvent.Scrub -> current.copy(
                engineState = PlaybackEngineState.Scrubbing(
                    targetPositionMs = event.positionMs,
                    previewRequestVersion = current.previewRequestVersion + 1L,
                    anchorToStart = event.anchorToStart,
                ),
                previewMode = PreviewMode.SCRUBBING,
                requestedPositionMs = event.positionMs,
                previewRequestVersion = current.previewRequestVersion + 1L,
                anchorToStart = event.anchorToStart,
                isPlaying = false,
                audioStarted = false,
                trimLoopPlayback = false,
            )
            is PlaybackRuntimeEvent.EnterTrim -> current.copy(
                engineState = PlaybackEngineState.PausedFrame(
                    positionMs = event.positionMs,
                    previewRequestVersion = current.previewRequestVersion,
                    anchorToStart = true,
                ),
                previewMode = PreviewMode.PAUSED,
                requestedPositionMs = event.positionMs,
                trimModeActive = true,
                trimLoopPlayback = false,
            )
            PlaybackRuntimeEvent.ExitTrim -> current.copy(
                trimModeActive = false,
                trimLoopPlayback = false,
            )
            is PlaybackRuntimeEvent.ApplyTrim -> current.copy(
                engineState = PlaybackEngineState.PausedFrame(
                    positionMs = event.positionMs,
                    previewRequestVersion = current.previewRequestVersion,
                    anchorToStart = true,
                ),
                previewMode = PreviewMode.PAUSED,
                requestedPositionMs = event.positionMs,
                anchorToStart = true,
                trimModeActive = false,
                trimLoopPlayback = false,
            )
            is PlaybackRuntimeEvent.TrimLoopRestart -> current.copy(
                engineState = PlaybackEngineState.Playing(startPositionMs = event.positionMs),
                previewMode = PreviewMode.PLAYING,
                requestedPositionMs = event.positionMs,
                previewRequestVersion = current.previewRequestVersion + 1L,
                anchorToStart = true,
                audioStarted = false,
                trimLoopPlayback = true,
            )
            is PlaybackRuntimeEvent.StopAt -> current.copy(
                engineState = PlaybackEngineState.PausedFrame(
                    positionMs = event.positionMs,
                    previewRequestVersion = current.previewRequestVersion,
                    anchorToStart = true,
                ),
                previewMode = PreviewMode.PAUSED,
                requestedPositionMs = event.positionMs,
                isPlaying = false,
                audioStarted = false,
                trimLoopPlayback = false,
            )
            PlaybackRuntimeEvent.AudioStarted -> current.copy(audioStarted = true)
        }
    }
}
