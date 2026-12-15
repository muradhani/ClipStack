package com.example.clipstack.core.renderer

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class LayoutMatrixCalculatorTest {
    @Test
    fun landscapeVideoInPortraitHalfCropsSidesOnly() {
        // 16:9 clip into a 9:8 half (9:16 canvas, top/bottom): keeps 9/8 / (16/9) of the width.
        val scale = coverCropScale(1920, 1080, 9f / 8f)
        assertEquals((9f / 8f) / (16f / 9f), scale[0], 1e-4f)
        assertEquals(1f, scale[1], 1e-4f)
    }

    @Test
    fun portraitVideoInWideRegionCropsTopAndBottomOnly() {
        val scale = coverCropScale(1080, 1920, 16f / 9f)
        assertEquals(1f, scale[0], 1e-4f)
        assertEquals((9f / 16f) / (16f / 9f), scale[1], 1e-4f)
    }

    @Test
    fun matchingAspectOrUnknownSizeIsNotCropped() {
        assertArrayEquals(floatArrayOf(1f, 1f), coverCropScale(1920, 1080, 16f / 9f), 1e-4f)
        assertArrayEquals(floatArrayOf(1f, 1f), coverCropScale(null, null, 1f), 1e-4f)
    }

    @Test
    fun nearestAspectPresetSnapsToTheClosestCanvas() {
        assertEquals(9f to 16f, nearestAspectPreset(1080f / 1920f))
        assertEquals(16f to 9f, nearestAspectPreset(1920f / 1080f))
        assertEquals(1f to 1f, nearestAspectPreset(0.98f))
        assertEquals(4f to 3f, nearestAspectPreset(1.3f))
        assertEquals(21f to 9f, nearestAspectPreset(2.4f))
    }
}
