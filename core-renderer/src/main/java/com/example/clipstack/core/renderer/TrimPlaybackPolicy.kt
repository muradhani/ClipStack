package com.example.clipstack.core.renderer

internal data class TrimWindow(
    val startMs: Long,
    val endMs: Long,
)

internal data class TrimStopDecision(
    val action: TrimBoundaryAction,
    val targetPositionMs: Long,
)

internal enum class TrimBoundaryAction {
    NONE,
    LOOP_TO_START,
    PAUSE_AT_END,
}

internal class TrimPlaybackPolicy {
    fun resolveWindow(
        durationMs: Long,
        trimStartFrac: Float,
        trimEndFrac: Float,
    ): TrimWindow {
        if (durationMs <= 0L) return TrimWindow(0L, 0L)
        return trimWindow(durationMs, trimStartFrac, trimEndFrac)
    }

    fun trimStartPositionMs(durationMs: Long, trimStartFrac: Float): Long {
        if (durationMs <= 0L) return 0L
        return (trimStartFrac * durationMs).toLong().coerceIn(0L, durationMs)
    }

    fun resolveResumePosition(currentPositionMs: Long, durationMs: Long, trimStartFrac: Float, trimEndFrac: Float): Long {
        val trimWindow = trimWindow(durationMs, trimStartFrac, trimEndFrac)
        if (durationMs <= 0L) return currentPositionMs
        return if (currentPositionMs < trimWindow.startMs || currentPositionMs >= trimWindow.endMs - 100L) {
            trimWindow.startMs
        } else {
            currentPositionMs
        }
    }

    fun evaluateStop(
        currentPositionMs: Long,
        durationMs: Long,
        trimStartFrac: Float,
        trimEndFrac: Float,
        loopWhenBoundaryReached: Boolean,
    ): TrimStopDecision {
        if (durationMs <= 100L) {
            return TrimStopDecision(action = TrimBoundaryAction.NONE, targetPositionMs = currentPositionMs)
        }
        val trimWindow = trimWindow(durationMs, trimStartFrac, trimEndFrac)
        val stopAtEnd = currentPositionMs >= trimWindow.endMs - 20L
        val driftedBeforeStart = currentPositionMs < trimWindow.startMs - 1200L
        return when {
            stopAtEnd -> TrimStopDecision(
                action = if (loopWhenBoundaryReached) TrimBoundaryAction.LOOP_TO_START else TrimBoundaryAction.PAUSE_AT_END,
                targetPositionMs = if (loopWhenBoundaryReached) trimWindow.startMs else trimWindow.endMs,
            )
            driftedBeforeStart -> TrimStopDecision(
                action = if (loopWhenBoundaryReached) TrimBoundaryAction.LOOP_TO_START else TrimBoundaryAction.PAUSE_AT_END,
                targetPositionMs = trimWindow.startMs,
            )
            else -> TrimStopDecision(action = TrimBoundaryAction.NONE, targetPositionMs = currentPositionMs)
        }
    }

    private fun trimWindow(durationMs: Long, trimStartFrac: Float, trimEndFrac: Float): TrimWindow {
        val startMs = (trimStartFrac * durationMs).toLong()
        val endMs = (trimEndFrac * durationMs).toLong()
        return TrimWindow(startMs = startMs, endMs = endMs)
    }
}
