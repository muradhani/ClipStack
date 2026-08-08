package com.example.clipstack.core.renderer

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackFramePacingTest {

    @Test
    fun `preview allows first frame once target is reached`() {
        assertTrue(
            FramePacingPolicy.renderDecision(
                mode = FramePacingMode.Preview(targetTimeUs = 990_000L),
                framePtsUs = 1_000_000L,
            ) == FrameRenderDecision.RENDER
        )
    }

    @Test
    fun `playback renders frames that are ahead of audio target`() {
        assertTrue(
            FramePacingPolicy.renderDecision(
                mode = FramePacingMode.Playback(
                    targetTimeUs = 1_000_000L,
                    lastRenderedPlaybackPtsUs = 950_000L,
                ),
                framePtsUs = 1_200_000L,
            ) == FrameRenderDecision.RENDER
        )
    }

    @Test
    fun `playback renders next frame when it is within pacing window`() {
        assertTrue(
            FramePacingPolicy.renderDecision(
                mode = FramePacingMode.Playback(
                    targetTimeUs = 1_000_000L,
                    lastRenderedPlaybackPtsUs = 990_000L,
                ),
                framePtsUs = 1_030_000L,
            ) == FrameRenderDecision.RENDER
        )
    }

    @Test
    fun `playback does not re-render the same frame`() {
        assertFalse(
            FramePacingPolicy.renderDecision(
                mode = FramePacingMode.Playback(
                    targetTimeUs = 1_000_000L,
                    lastRenderedPlaybackPtsUs = 1_030_000L,
                ),
                framePtsUs = 1_030_000L,
            ) == FrameRenderDecision.RENDER
        )
    }
}
