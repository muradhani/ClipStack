package com.example.clipstack.core.renderer

import com.example.clipstack.domain.editor.PlaybackState
import com.example.clipstack.domain.usecase.TrackDragUseCase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Single owner of all playback state: play/pause/seek/scrub/trim.
 * Coordinates RenderIntent and Trim boundaries.
 */
internal class PlaybackManager(
    private val requestGlRender: () -> Unit,
    private val flushDecoders: (positionUs: Long) -> Unit,
) {
    // ─── State ─────────────────────────────────────────────────────

    private sealed interface Phase {
        data object Playing : Phase
        data class Paused(val positionMs: Long) : Phase
        data class Scrubbing(val resumeOnEnd: Boolean) : Phase
    }

    @Volatile private var phase: Phase = Phase.Paused(0L)
    @Volatile private var durationMs: Long = 0L
    @Volatile private var manualPositionMs: Long = 0L
    
    // Trim: committed range + optional draft (non-null = trim mode active)
    private var trimStart: Float = 0f
    private var trimEnd: Float = 1f
    private var trimDraft: Pair<Float, Float>? = null
    private var trimAnchorToStart: Boolean = true

    // Preview versioning for decoder dedup
    private var previewVersion: Long = 0L

    // ─── Observable outputs ────────────────────────────────────────

    private val _renderIntent = MutableStateFlow<RenderIntent>(RenderIntent.ShowFrame(0L))
    val renderIntent: StateFlow<RenderIntent> = _renderIntent.asStateFlow()

    // ─── Configuration ─────────────────────────────────────────────

    fun setDuration(ms: Long) { durationMs = ms }
    fun getDurationMs(): Long = durationMs

    // ─── Playback Control ──────────────────────────────────────────

    private fun seekAndShowPreview(
        positionMs: Long,
        anchorToStart: Boolean = true,
    ) {
        manualPositionMs = positionMs
        previewVersion++
        _renderIntent.value = RenderIntent.ShowPreview(
            positionUs = positionMs * 1000L,
            requestVersion = previewVersion,
            anchorToStart = anchorToStart,
        )
        requestGlRender()
    }

    fun play() {
        val pos = resolvePlayPosition()
        manualPositionMs = pos
        phase = Phase.Playing
        previewVersion++
        _renderIntent.value = RenderIntent.PlayForward
        flushDecoders(pos * 1000L)
        requestGlRender()
    }

    fun playFrom(positionMs: Long) {
        manualPositionMs = positionMs
        phase = Phase.Playing
        previewVersion++
        _renderIntent.value = RenderIntent.PlayForward
        flushDecoders(positionMs * 1000L)
        requestGlRender()
    }

    fun pause(currentPositionMs: Long) {
        manualPositionMs = currentPositionMs
        phase = Phase.Paused(currentPositionMs)
        previewVersion++
        _renderIntent.value = RenderIntent.ShowFrame(currentPositionMs * 1000L)
        requestGlRender()
    }

    fun seekTo(positionMs: Long, videoOnly: Boolean = false) {
        manualPositionMs = positionMs
        if (phase !is Phase.Playing) {
            phase = Phase.Paused(positionMs)
            previewVersion++
            _renderIntent.value = RenderIntent.ShowFrame(positionMs * 1000L)
        }
        requestGlRender()
    }

    fun seekPreviewTo(positionMs: Long) {
        phase = Phase.Scrubbing(resumeOnEnd = false)
        seekAndShowPreview(positionMs, anchorToStart = trimAnchorToStart)
    }

    // ─── Scrub ─────────────────────────────────────────────────────

    fun scrubStart(isPlaying: Boolean, currentPositionMs: Long) {
        manualPositionMs = currentPositionMs
        phase = Phase.Scrubbing(resumeOnEnd = isPlaying)
    }

    fun scrubMove(positionMs: Long) {
        seekAndShowPreview(positionMs, anchorToStart = true)
    }

    fun scrubEnd(positionMs: Long) {
        val resume = (phase as? Phase.Scrubbing)?.resumeOnEnd ?: false
        if (resume) {
            playFrom(positionMs)
        } else {
            phase = Phase.Paused(positionMs)
            seekAndShowPreview(positionMs, anchorToStart = true)
        }
    }

    // ─── Trim ──────────────────────────────────────────────────────

    fun enterTrimMode(currentPositionMs: Long) {
        trimDraft = trimStart to trimEnd
        manualPositionMs = currentPositionMs
        phase = Phase.Paused(currentPositionMs)
        previewVersion++
        _renderIntent.value = RenderIntent.ShowFrame(currentPositionMs * 1000L)
        requestGlRender()
    }

    fun updateTrimDraft(start: Float, end: Float, anchorToStart: Boolean) {
        val (s, e) = TrackDragUseCase.clampRange(start, end)
        trimDraft = s to e
        trimAnchorToStart = anchorToStart
        val anchorFrac = if (anchorToStart) s else e
        val pos = (anchorFrac * durationMs).toLong()
        seekAndShowPreview(pos, anchorToStart = anchorToStart)
    }

    fun applyTrim() {
        val draft = trimDraft ?: return
        trimStart = draft.first
        trimEnd = draft.second
        trimDraft = null
        val startPos = (trimStart * durationMs).toLong()
        phase = Phase.Paused(startPos)
        seekTo(startPos, videoOnly = false)
    }

    fun exitTrimMode() {
        trimDraft = null
        val pos = manualPositionMs
        seekTo(pos, videoOnly = false)
    }

    fun setCommittedTrim(start: Float, end: Float) {
        val (s, e) = TrackDragUseCase.clampRange(start, end)
        trimStart = s
        trimEnd = e
    }

    fun getCommittedTrim(): Pair<Float, Float> = trimStart to trimEnd

    // ─── Frame Tick ────────────────────────────────────────────────

    fun onFrameTick(currentPosMs: Long) {
        if (phase !is Phase.Playing || durationMs <= 0L) return

        val (windowStart, windowEnd) = activeTrimWindowMs()

        if (currentPosMs >= windowEnd - 20L || currentPosMs < windowStart - 1200L) {
            // Loop back to start
            playFrom(windowStart)
        }
    }

    // ─── Surface lifecycle ─────────────────────────────────────────

    fun onSurfaceAttached(currentPositionMs: Long) {
        manualPositionMs = currentPositionMs
        if (phase !is Phase.Playing) {
            previewVersion++
            _renderIntent.value = RenderIntent.ShowFrame(currentPositionMs * 1000L)
        }
    }

    // ─── Queries ───────────────────────────────────────────────────

    fun isPlaying(): Boolean = phase is Phase.Playing

    fun getCurrentPositionMs(): Long = manualPositionMs

    fun isInTrimMode(): Boolean = trimDraft != null
    
    fun getTrimRange(): Pair<Float, Float> = trimDraft ?: (trimStart to trimEnd)

    // ─── Reset ─────────────────────────────────────────────────────

    fun reset() {
        phase = Phase.Paused(0L)
        manualPositionMs = 0L
        trimStart = 0f
        trimEnd = 1f
        trimDraft = null
        trimAnchorToStart = true
        previewVersion = 0L
        durationMs = 0L
        _renderIntent.value = RenderIntent.ShowFrame(0L)
    }

    // ─── Private helpers ───────────────────────────────────────────

    private fun resolvePlayPosition(): Long {
        val (start, end) = activeTrimWindowMs()
        return if (manualPositionMs < start || manualPositionMs >= end - 100L) start else manualPositionMs
    }

    private fun activeTrimWindowMs(): Pair<Long, Long> {
        val s = trimDraft?.first ?: trimStart
        val e = trimDraft?.second ?: trimEnd
        return (s * durationMs).toLong() to (e * durationMs).toLong()
    }
}
