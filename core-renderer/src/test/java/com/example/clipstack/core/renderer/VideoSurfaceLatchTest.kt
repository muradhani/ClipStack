package com.example.clipstack.core.renderer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoSurfaceLatchTest {

    @Test
    fun `recovery without callback can latch first frame`() {
        val latch = VideoSurfaceLatch()
        val adapter = FakeSurfaceTextureAdapter(timestamp = 1_000L)
        val matrix = FloatArray(16)

        val result = latch.latch(
            surfaceTexture = adapter,
            allowRecoveryWithoutCallback = true,
            transformMatrix = matrix,
        )

        assertNotNull(result)
        assertTrue(latch.hasPresentedFrame())
        assertEquals(1_000L, result?.timestampNs)
        assertEquals(1, adapter.updateCalls)
    }

    @Test
    fun `playback latch does nothing before callback when no frame has been presented`() {
        val latch = VideoSurfaceLatch()
        val adapter = FakeSurfaceTextureAdapter(timestamp = 2_000L)

        val result = latch.latch(
            surfaceTexture = adapter,
            allowRecoveryWithoutCallback = false,
            transformMatrix = FloatArray(16),
        )

        assertNull(result)
        assertFalse(latch.hasPresentedFrame())
        assertEquals(0, adapter.updateCalls)
    }

    @Test
    fun `callback-driven latch presents frame and keeps preview version`() {
        val latch = VideoSurfaceLatch()
        val adapter = FakeSurfaceTextureAdapter(timestamp = 3_000L)
        latch.onFrameAvailable(timestampNs = 3_000L)

        val result = latch.latch(
            surfaceTexture = adapter,
            previewRequestVersion = 9L,
            allowRecoveryWithoutCallback = false,
            transformMatrix = FloatArray(16),
        )

        assertNotNull(result)
        assertEquals(3_000L, result?.timestampNs)
        assertEquals(9L, result?.previewRequestVersion)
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
        val result = latch.latch(
            surfaceTexture = failing,
            previewRequestVersion = 5L,
            allowRecoveryWithoutCallback = false,
            transformMatrix = FloatArray(16),
        )

        assertNotNull(result)
        assertEquals(4_000L, result?.timestampNs)
        assertEquals(5L, result?.previewRequestVersion)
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
