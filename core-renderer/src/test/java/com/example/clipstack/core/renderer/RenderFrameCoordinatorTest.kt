package com.example.clipstack.core.renderer

import org.junit.Assert.assertEquals
import org.junit.Test

class RenderFrameCoordinatorTest {

    private val coordinator = RenderFrameCoordinator()

    @Test
    fun `consumes pending seek and clears it`() {
        val result = coordinator.consumePendingSeek(12_345L)

        assertEquals(12_345L, result.consumedSeekUs)
        assertEquals(Long.MIN_VALUE, result.remainingSeekUs)
    }

    @Test
    fun `uses seek target when seek was consumed`() {
        val result = coordinator.resolveTargetTimeUs(
            consumedSeekUs = 88_000L,
            currentPositionMs = 3_000L,
        )

        assertEquals(88_000L, result)
    }

    @Test
    fun `uses current position when no seek was consumed`() {
        val result = coordinator.resolveTargetTimeUs(
            consumedSeekUs = Long.MIN_VALUE,
            currentPositionMs = 3_000L,
        )

        assertEquals(3_000_000L, result)
    }
}
