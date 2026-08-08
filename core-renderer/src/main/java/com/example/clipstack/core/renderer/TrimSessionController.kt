package com.example.clipstack.core.renderer

internal data class TrimStateSnapshot(
    val committedStartFrac: Float,
    val committedEndFrac: Float,
    val draftStartFrac: Float,
    val draftEndFrac: Float,
    val activeHandle: TrimHandle?,
    val isInTrimMode: Boolean,
) {
    fun activeFractions(): Pair<Float, Float> = draftStartFrac to draftEndFrac
}

internal class TrimSessionController {
    private var committedStartFrac: Float = 0f
    private var committedEndFrac: Float = 1f
    private var draftSession: TrimSession? = null

    fun reset() {
        committedStartFrac = 0f
        committedEndFrac = 1f
        draftSession = null
    }

    fun setCommittedFractions(start: Float, end: Float) {
        committedStartFrac = start.coerceIn(0f, 1f)
        committedEndFrac = end.coerceIn(0f, 1f).coerceAtLeast(committedStartFrac + 0.01f)
    }

    fun enterTrimMode() {
        draftSession = TrimSession(
            draftStartFrac = committedStartFrac,
            draftEndFrac = committedEndFrac,
            activeHandle = TrimHandle.START,
        )
    }

    fun updateDraft(start: Float, end: Float, anchorToStart: Boolean) {
        val draftStart = start.coerceIn(0f, 1f)
        val draftEnd = end.coerceIn(0f, 1f).coerceAtLeast(draftStart + 0.01f)
        draftSession = TrimSession(
            draftStartFrac = draftStart,
            draftEndFrac = draftEnd,
            activeHandle = if (anchorToStart) TrimHandle.START else TrimHandle.END,
        )
    }

    fun applyDraft() {
        val session = draftSession ?: return
        committedStartFrac = session.draftStartFrac
        committedEndFrac = session.draftEndFrac
        draftSession = null
    }

    fun cancelDraft() {
        draftSession = null
    }

    fun snapshot(): TrimStateSnapshot {
        val session = draftSession
        return TrimStateSnapshot(
            committedStartFrac = committedStartFrac,
            committedEndFrac = committedEndFrac,
            draftStartFrac = session?.draftStartFrac ?: committedStartFrac,
            draftEndFrac = session?.draftEndFrac ?: committedEndFrac,
            activeHandle = session?.activeHandle,
            isInTrimMode = session != null,
        )
    }

    fun activeWindow(durationMs: Long): TrimWindow {
        val snapshot = snapshot()
        return TrimWindow(
            startMs = (snapshot.draftStartFrac * durationMs).toLong().coerceIn(0L, durationMs),
            endMs = (snapshot.draftEndFrac * durationMs).toLong().coerceIn(0L, durationMs),
        )
    }

    fun committedWindow(durationMs: Long): TrimWindow {
        return TrimWindow(
            startMs = (committedStartFrac * durationMs).toLong().coerceIn(0L, durationMs),
            endMs = (committedEndFrac * durationMs).toLong().coerceIn(0L, durationMs),
        )
    }
}
