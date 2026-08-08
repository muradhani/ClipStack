package com.example.clipstack.domain.usecase

import com.example.clipstack.domain.editor.PlaybackController

/**
 * Applies trim-position changes to the playback engine and seeks
 * to the start of the trimmed region so the preview stays in sync.
 */
class UpdateTrimUseCase(private val controller: PlaybackController) {

    data class SeekResult(val positionMs: Long, val progress: Float)

    /** Apply a main-video trim and seek to the new start. */
    fun applyMainTrim(start: Float, end: Float, durationMs: Long, anchorToStart: Boolean): SeekResult {
        controller.setMainTrimFraction(start, end)
        controller.applyTrimPreview()
        val seekPos = (start * durationMs).toLong()
        return SeekResult(
            positionMs = seekPos,
            progress = if (durationMs > 0) seekPos.toFloat() / durationMs else 0f,
        )
    }

    /** Seek to a fraction of the total duration (used after gameplay trim changes). */
    fun seekToFraction(fraction: Float, durationMs: Long): SeekResult {
        val seekPos = (fraction * durationMs).toLong()
        controller.seekTo(seekPos, videoOnly = false)
        return SeekResult(
            positionMs = seekPos,
            progress = if (durationMs > 0) seekPos.toFloat() / durationMs else 0f,
        )
    }
}
