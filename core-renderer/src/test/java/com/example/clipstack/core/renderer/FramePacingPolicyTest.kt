package com.example.clipstack.core.renderer

import org.junit.Assert.assertEquals
import org.junit.Test

class FramePacingPolicyTest {

    @Test
    fun `hold mode completes once target frame is reached`() {
        val decision = FramePacingPolicy.completionDecision(
            mode = FramePacingMode.Hold(targetTimeUs = 1_000_000L),
            framePtsUs = 980_000L,
        )

        assertEquals(FrameCompletionDecision.COMPLETE, decision)
    }

    @Test
    fun `preview mode keeps decoding until target is crossed`() {
        val decision = FramePacingPolicy.completionDecision(
            mode = FramePacingMode.Preview(targetTimeUs = 1_000_000L),
            framePtsUs = 900_000L,
        )

        assertEquals(FrameCompletionDecision.KEEP_DECODING, decision)
    }

    @Test
    fun `preview mode completes when frame is close enough to target`() {
        val decision = FramePacingPolicy.completionDecision(
            mode = FramePacingMode.Preview(targetTimeUs = 1_000_000L),
            framePtsUs = 1_020_000L,
        )

        assertEquals(FrameCompletionDecision.COMPLETE, decision)
    }
}
