package com.example.clipstack.domain.usecase

import com.example.clipstack.domain.editor.PlaybackController
import com.example.clipstack.domain.editor.TrackType
import com.example.clipstack.domain.editor.TrimState

/**
 * Centralizes the effect of committing trim changes for any track.
 */
class ApplyTrackTrimUseCase(
    private val controller: PlaybackController,
) {
    data class TrimApplyResult(
        val trimState: TrimState,
        val positionMs: Long? = null,
    )

    fun apply(trimState: TrimState, track: TrackType, durationMs: Long): TrimApplyResult {
        val trackTrim = trimState.track(track)
        val positionMs = when (track) {
            TrackType.MAIN -> {
                controller.setMainTrimFraction(trackTrim.start, trackTrim.end)
                seekToFraction(trackTrim.start, durationMs)
            }
            TrackType.GAME -> seekToFraction(trackTrim.start, durationMs)
            TrackType.SUB -> null
        }

        return TrimApplyResult(
            trimState = trimState,
            positionMs = positionMs,
        )
    }

    private fun seekToFraction(fraction: Float, durationMs: Long): Long {
        val seekPos = (fraction * durationMs).toLong()
        controller.seekTo(seekPos)
        return seekPos
    }
}
