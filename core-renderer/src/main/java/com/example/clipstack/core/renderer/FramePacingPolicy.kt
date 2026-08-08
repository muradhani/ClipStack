package com.example.clipstack.core.renderer

internal sealed interface FramePacingMode {
    data class Playback(
        val targetTimeUs: Long,
        val lastRenderedPlaybackPtsUs: Long,
    ) : FramePacingMode

    data class Preview(
        val targetTimeUs: Long,
    ) : FramePacingMode

    data class Hold(
        val targetTimeUs: Long,
    ) : FramePacingMode

    data object None : FramePacingMode
}

internal enum class FrameRenderDecision {
    RENDER,
    SKIP,
}

internal enum class FrameCompletionDecision {
    KEEP_DECODING,
    COMPLETE,
}

internal object FramePacingPolicy {
    private const val PLAYBACK_FRAME_EARLY_TOLERANCE_US = 33_000L
    private const val PREVIEW_FRAME_COMPLETION_TOLERANCE_US = 50_000L
    private const val PREVIEW_FRAME_CROSSED_TARGET_TOLERANCE_US = 33_000L

    fun renderDecision(
        mode: FramePacingMode,
        framePtsUs: Long,
    ): FrameRenderDecision {
        return when (mode) {
            is FramePacingMode.Playback -> {
                // Playback is continuous: skip frames before the start target
                // (to avoid showing pre-seek frames), but never reject frames
                // for being "too far ahead" because the target is a starting
                // point, not a moving clock. The GL thread picks up the latest
                // available frame on each draw.
                when {
                    framePtsUs < mode.targetTimeUs - PLAYBACK_FRAME_EARLY_TOLERANCE_US ->
                        FrameRenderDecision.SKIP
                    // Only skip if we've rendered at least one frame AND this frame is behind it
                    mode.lastRenderedPlaybackPtsUs != Long.MIN_VALUE && framePtsUs <= mode.lastRenderedPlaybackPtsUs ->
                        FrameRenderDecision.SKIP
                    else ->
                        FrameRenderDecision.RENDER
                }
            }

            is FramePacingMode.Preview -> {
                if (framePtsUs >= mode.targetTimeUs - PLAYBACK_FRAME_EARLY_TOLERANCE_US) {
                    FrameRenderDecision.RENDER
                } else {
                    FrameRenderDecision.SKIP
                }
            }

            is FramePacingMode.Hold -> {
                if (framePtsUs >= mode.targetTimeUs - PLAYBACK_FRAME_EARLY_TOLERANCE_US) {
                    FrameRenderDecision.RENDER
                } else {
                    FrameRenderDecision.SKIP
                }
            }

            FramePacingMode.None -> FrameRenderDecision.RENDER
        }
    }

    fun completionDecision(
        mode: FramePacingMode,
        framePtsUs: Long,
    ): FrameCompletionDecision {
        return when (mode) {
            is FramePacingMode.Playback -> FrameCompletionDecision.KEEP_DECODING
            is FramePacingMode.Hold -> {
                if (framePtsUs >= mode.targetTimeUs - PLAYBACK_FRAME_EARLY_TOLERANCE_US) {
                    FrameCompletionDecision.COMPLETE
                } else {
                    FrameCompletionDecision.KEEP_DECODING
                }
            }

            is FramePacingMode.Preview -> {
                val isExactEnough = kotlin.math.abs(framePtsUs - mode.targetTimeUs) <= PREVIEW_FRAME_COMPLETION_TOLERANCE_US
                val crossedTarget = framePtsUs >= mode.targetTimeUs - PREVIEW_FRAME_CROSSED_TARGET_TOLERANCE_US
                if (isExactEnough || crossedTarget) {
                    FrameCompletionDecision.COMPLETE
                } else {
                    FrameCompletionDecision.KEEP_DECODING
                }
            }

            FramePacingMode.None -> FrameCompletionDecision.KEEP_DECODING
        }
    }
}
