package com.example.clipstack.domain.usecase

import com.example.clipstack.domain.editor.PlaybackController

class TrimInteractionUseCase(
    private val controller: PlaybackController,
    private val updateTrimUseCase: UpdateTrimUseCase,
) {
    data class PreviewResult(
        val start: Float,
        val end: Float,
        val positionMs: Long,
        val progress: Float,
    )

    data class CommitResult(
        val positionMs: Long,
        val progress: Float,
    )

    fun preview(start: Float, end: Float, durationMs: Long, anchorToStart: Boolean): PreviewResult {
        controller.updateTrimPreview(start, end, anchorToStart)
        val positionMs = ((if (anchorToStart) start else end) * durationMs).toLong()
        return PreviewResult(
            start = start,
            end = end,
            positionMs = positionMs,
            progress = if (durationMs > 0) positionMs.toFloat() / durationMs else 0f,
        )
    }

    fun apply(start: Float, end: Float, durationMs: Long): CommitResult {
        val result = updateTrimUseCase.applyMainTrim(start, end, durationMs, true)
        return CommitResult(result.positionMs, result.progress)
    }

    fun cancel(): Pair<Float, Float> {
        controller.exitTrimMode()
        return controller.getMainTrimRange()
    }
}
