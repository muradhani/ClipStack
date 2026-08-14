package com.example.clipstack.core.renderer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoSurfaceLatchTest {

    @Test
    fun `recovery without callback can latch first frame`() {
        val latch = VideoSurfaceLatch()
        val adapter = FakeSurfaceTextureAdapter(timestamp = 1_000L)
        val matrix = FloatArray(16)

        val success = latch.latch(
            surfaceTexture = adapter,
            allowRecoveryWithoutCallback = true,
            transformMatrix = matrix,
        )

        assertTrue(success)
        assertTrue(latch.hasPresentedFrame())
        assertEquals(1_000L, latch.lastPresentedTimestampNs)
        assertEquals(1, adapter.updateCalls)
    }

    @Test
    fun `playback latch does nothing before callback when no frame has been presented`() {
        val latch = VideoSurfaceLatch()
        val adapter = FakeSurfaceTextureAdapter(timestamp = 2_000L)

        val success = latch.latch(
            surfaceTexture = adapter,
            allowRecoveryWithoutCallback = false,
            transformMatrix = FloatArray(16),
        )

        assertFalse(success)
        assertFalse(latch.hasPresentedFrame())
        assertEquals(0, adapter.updateCalls)
    }

    @Test
    fun `callback-driven latch presents frame`() {
        val latch = VideoSurfaceLatch()
        val adapter = FakeSurfaceTextureAdapter(timestamp = 3_000L)
        latch.onFrameAvailable(timestampNs = 3_000L)

        val success = latch.latch(
            surfaceTexture = adapter,
            allowRecoveryWithoutCallback = false,
            transformMatrix = FloatArray(16),
        )

        assertTrue(success)
        assertEquals(3_000L, latch.lastPresentedTimestampNs)
        assertTrue(latch.hasPresentedFrame())
        assertEquals(1, adapter.updateCalls)
    }

    @Test
    fun `failed latch reuses last presented frame once available`() {
        val latch = VideoSurfaceLatch()
        val first = FakeSurfaceTextureAdapter(timestamp = 4_000L)
        latch.onFrameAvailable(timestampNs = 4_000L)
        latch.latch(
            surfaceTexture = first,
            allowRecoveryWithoutCallback = false,
            transformMatrix = FloatArray(16),
        )

        val failing = FakeSurfaceTextureAdapter(
            timestamp = 5_000L,
            throwOnUpdate = true,
        )
        latch.onFrameAvailable(timestampNs = 5_000L)
        val success = latch.latch(
            surfaceTexture = failing,
            allowRecoveryWithoutCallback = false,
            transformMatrix = FloatArray(16),
        )

        assertTrue(success)
        assertEquals(4_000L, latch.lastPresentedTimestampNs)
    }

    private class FakeSurfaceTextureAdapter(
        override val timestamp: Long,
        private val throwOnUpdate: Boolean = false,
    ) : SurfaceTextureAdapter {
        var updateCalls: Int = 0
            private set

        override fun updateTexImage() {
            updateCalls += 1
            if (throwOnUpdate) {
                throw RuntimeException("no frame")
            }
        }

        override fun getTransformMatrix(transformMatrix: FloatArray) {
            if (transformMatrix.isNotEmpty()) {
                transformMatrix[0] = 1f
            }
        }
    }
}
