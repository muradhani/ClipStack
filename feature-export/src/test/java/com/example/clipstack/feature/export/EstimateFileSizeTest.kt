package com.example.clipstack.feature.export

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EstimateFileSizeTest {

    private fun size(sourceFps: Float = 0f, hevc: Boolean = false) =
        ExportViewModel.estimateFileSize("Best", "1080p", 60, 10_000, sourceFps, hevc)

    @Test
    fun slowSourceShrinksTheEstimateLikeTheExporter() {
        assertEquals(size() / 2.0, size(sourceFps = 30f).toDouble(), 2.0)
    }

    @Test
    fun unknownSourceFpsKeepsTheRequestedEstimate() {
        assertEquals(size(), size(sourceFps = 0f))
    }

    @Test
    fun hevcIsSmallerThanH264() {
        assertTrue(size(hevc = true) < size())
    }
}
