package com.example.clipstack.core.export

import org.junit.Assert.assertEquals
import org.junit.Test

class EffectiveBitrateTest {
    @Test
    fun sourceAtOrAboveRequestedFpsKeepsTheBudget() {
        assertEquals(8_000_000, effectiveBitrate(8_000_000, 30, 30f))
        assertEquals(8_000_000, effectiveBitrate(8_000_000, 30, 60f))
    }

    @Test
    fun slowerSourceScalesTheBudgetDown() {
        assertEquals(10_000_000, effectiveBitrate(20_000_000, 60, 30f))
        assertEquals(15_000_000, effectiveBitrate(20_000_000, 60, 45f))
    }

    @Test
    fun scalingIsFlooredAtHalfAndUnknownFpsIsIgnored() {
        assertEquals(10_000_000, effectiveBitrate(20_000_000, 60, 10f))
        assertEquals(20_000_000, effectiveBitrate(20_000_000, 60, 0f))
    }
}
