package com.example.clipstack.domain.usecase

import com.example.clipstack.domain.editor.PlaybackController

/**
 * Centralized timeline preview interaction for both main editor scrub and trim preview.
 */
class PreviewTimelineUseCase(
    private val controller: PlaybackController,
) {
    data class PositionResult(
        val positionMs: Long,
        val progress: Float,
    )

    data class TrimPreviewResult(
        val start: Float,
        val end: Float,
        val positionMs: Long,
        val progress: Float,
    )

    private var wasPlayingBeforeScrub = false

    fun scrubStart(fraction: Float, durationMs: Long, isPlaying: Boolean): PositionResult {
        wasPlayingBeforeScrub = isPlaying
        if (isPlaying) controller.pause()
        return scrubUpdate(fraction, durationMs)
    }

    fun scrubUpdate(fraction: Float, durationMs: Long): PositionResult {
        val clamped = fraction.coerceIn(0f, 1f)
        val positionMs = (clamped * durationMs).toLong()
        controller.seekPreviewTo(positionMs)
        return PositionResult(
            positionMs = positionMs,
            progress = clamped,
        )
    }

    fun scrubEnd(currentTimeMs: Long): Boolean {
        return if (wasPlayingBeforeScrub) {
            controller.playFrom(currentTimeMs)
            true
        } else {
            controller.seekTo(currentTimeMs, videoOnly = false)
            false
        }
    }

    fun previewTrim(start: Float, end: Float, durationMs: Long, anchorToStart: Boolean): TrimPreviewResult {
        val safeStart = start.coerceIn(0f, 1f)
        val safeEnd = end.coerceIn(0f, 1f).coerceAtLeast(safeStart + 0.01f).coerceAtMost(1f)
        controller.updateTrimPreview(safeStart, safeEnd, anchorToStart)
        val anchorFraction = if (anchorToStart) safeStart else safeEnd
        val positionMs = (anchorFraction * durationMs).toLong()
        return TrimPreviewResult(
            start = safeStart,
            end = safeEnd,
            positionMs = positionMs,
            progress = if (durationMs > 0) positionMs.toFloat() / durationMs else 0f,
        )
    }
}
