package com.example.clipstack.core.export

import org.junit.Assert.assertEquals
import org.junit.Test

class SubtitleFitScaleTest {
    @Test
    fun `caption within limits is not scaled`() {
        assertEquals(1f, fitScale(0.5f, 0.1f, 0.8f, 0.15f), 0.0001f)
    }

    @Test
    fun `too wide caption shrinks to the width limit`() {
        assertEquals(0.5f, fitScale(1.6f, 0.05f, 0.8f, 0.15f), 0.0001f)
    }

    @Test
    fun `too tall caption shrinks to the height limit`() {
        assertEquals(0.5f, fitScale(0.4f, 0.3f, 0.8f, 0.15f), 0.0001f)
    }
}
