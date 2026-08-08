package com.example.clipstack.core.renderer

import com.example.clipstack.domain.Subtitle

internal class RenderFrameCoordinator {
    fun consumePendingSeek(pendingSeekUs: Long): RenderSeekDecision {
        return if (pendingSeekUs != Long.MIN_VALUE) {
            RenderSeekDecision(
                consumedSeekUs = pendingSeekUs,
                remainingSeekUs = Long.MIN_VALUE,
            )
        } else {
            RenderSeekDecision(
                consumedSeekUs = Long.MIN_VALUE,
                remainingSeekUs = Long.MIN_VALUE,
            )
        }
    }

    fun resolveTargetTimeUs(consumedSeekUs: Long, currentPositionMs: Long): Long {
        return if (consumedSeekUs != Long.MIN_VALUE) consumedSeekUs else currentPositionMs * 1000L
    }

    fun activeSubtitles(subtitles: List<Subtitle>, currentTimeMs: Long): List<Subtitle> {
        return subtitles.filter { subtitle ->
            currentTimeMs >= subtitle.startTimeMs && currentTimeMs < subtitle.endTimeMs
        }
    }
}

internal data class RenderSeekDecision(
    val consumedSeekUs: Long,
    val remainingSeekUs: Long,
)
