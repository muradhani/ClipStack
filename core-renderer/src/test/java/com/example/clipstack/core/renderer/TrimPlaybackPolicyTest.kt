package com.example.clipstack.core.renderer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrimPlaybackPolicyTest {

    private val policy = TrimPlaybackPolicy()

    @Test
    fun `resume position snaps to trim start when current position is after trim end`() {
        val result = policy.resolveResumePosition(
            currentPositionMs = 8_500L,
            durationMs = 10_000L,
            trimStartFrac = 0.2f,
            trimEndFrac = 0.6f,
        )

        assertEquals(2_000L, result)
    }

    @Test
    fun `resume position keeps current position when inside trim window`() {
        val result = policy.resolveResumePosition(
            currentPositionMs = 3_500L,
            durationMs = 10_000L,
            trimStartFrac = 0.2f,
            trimEndFrac = 0.6f,
        )

        assertEquals(3_500L, result)
    }

    @Test
    fun `stop decision stops at draft trim end`() {
        val result = policy.evaluateStop(
            currentPositionMs = 6_100L,
            durationMs = 10_000L,
            trimStartFrac = 0.2f,
            trimEndFrac = 0.6f,
            loopWhenBoundaryReached = false,
        )

        assertEquals(TrimBoundaryAction.PAUSE_AT_END, result.action)
        assertEquals(6_000L, result.targetPositionMs)
    }

    @Test
    fun `stop decision continues before trim end`() {
        val result = policy.evaluateStop(
            currentPositionMs = 5_900L,
            durationMs = 10_000L,
            trimStartFrac = 0.2f,
            trimEndFrac = 0.6f,
            loopWhenBoundaryReached = false,
        )

        assertEquals(TrimBoundaryAction.NONE, result.action)
        assertEquals(5_900L, result.targetPositionMs)
    }

    @Test
    fun `window resolution maps fractions into duration`() {
        val result = policy.resolveWindow(
            durationMs = 12_000L,
            trimStartFrac = 0.25f,
            trimEndFrac = 0.75f,
        )

        assertEquals(3_000L, result.startMs)
        assertEquals(9_000L, result.endMs)
    }

    @Test
    fun `stop decision snaps back to trim start when playback drifts before window`() {
        val result = policy.evaluateStop(
            currentPositionMs = 500L,
            durationMs = 10_000L,
            trimStartFrac = 0.2f,
            trimEndFrac = 0.6f,
            loopWhenBoundaryReached = false,
        )

        assertEquals(TrimBoundaryAction.PAUSE_AT_END, result.action)
        assertEquals(2_000L, result.targetPositionMs)
    }

    @Test
    fun `stop decision loops to start when looping enabled`() {
        val result = policy.evaluateStop(
            currentPositionMs = 6_100L,
            durationMs = 10_000L,
            trimStartFrac = 0.2f,
            trimEndFrac = 0.6f,
            loopWhenBoundaryReached = true,
        )

        assertEquals(TrimBoundaryAction.LOOP_TO_START, result.action)
        assertEquals(2_000L, result.targetPositionMs)
    }
}
