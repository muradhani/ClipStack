package com.example.clipstack.core.export

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GameplayLoopPlanTest {
    private val second = 1_000_000L

    @Test
    fun visibleFromTheStartPlaysWholeClipsAndEndsExactly() {
        val plan = checkNotNull(gameplayLoopPlan(4 * second, 0L, 10 * second))
        assertEquals(listOf(4 * second, 4 * second, 2 * second), plan.map { it.endUs - it.startUs })
        assertTrue(plan[0].isWhole && plan[1].isWhole && !plan[2].isWhole)
    }

    @Test
    fun clipStartsFromItsBeginningWhereItBecomesVisible() {
        // Visible from 3 s with a 4 s clip: at t=0..3 s the hidden clip is at 1..4 s,
        // so the first piece enters at 1 s and the next whole clip starts exactly at 3 s.
        val plan = checkNotNull(gameplayLoopPlan(4 * second, 3 * second, 10 * second))
        assertEquals(1 * second, plan[0].startUs)
        assertEquals(4 * second, plan[0].endUs)
        assertEquals(10 * second, plan.sumOf { it.endUs - it.startUs })
    }

    @Test
    fun clipAlreadyRunningBeforeTheTrimStartEntersPartWay() {
        // Became visible 1 s before the export starts, so the export begins 1 s into the clip.
        val plan = checkNotNull(gameplayLoopPlan(4 * second, -1 * second, 5 * second))
        assertEquals(1 * second, plan[0].startUs)
        assertEquals(5 * second, plan.sumOf { it.endUs - it.startUs })
    }

    @Test
    fun unknownDurationsOrVeryShortClipsFallBackToLooping() {
        assertNull(gameplayLoopPlan(0L, 0L, 10 * second))
        assertNull(gameplayLoopPlan(second / 10, 0L, 60 * second))
    }

    @Test
    fun encoderAttemptsRelaxTheRequestStepByStep() {
        val attempts = encoderAttempts(hevc = true, hardware = true)
        assertEquals(EncoderAttempt(hevc = true, cbr = true, hardware = true), attempts.first())
        assertEquals(EncoderAttempt(hevc = false, cbr = false, hardware = false), attempts.last())
        assertEquals(4, attempts.size)
        assertEquals(3, encoderAttempts(hevc = false, hardware = true).size)
    }
}
