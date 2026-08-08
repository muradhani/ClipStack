package com.example.clipstack.core.renderer

internal class VideoSurfaceLatch {
    @Volatile
    private var frameAvailable = false
    private var latestFrameTimestampNs = Long.MIN_VALUE
    private var lastPresentedTimestampNs = Long.MIN_VALUE
    private var hasPresentedFrame = false

    fun onFrameAvailable(timestampNs: Long) {
        frameAvailable = true
        latestFrameTimestampNs = timestampNs
    }

    fun latch(
        surfaceTexture: SurfaceTextureAdapter,
        previewRequestVersion: Long? = null,
        allowRecoveryWithoutCallback: Boolean,
        transformMatrix: FloatArray,
    ): PresentedFrame? {
        val shouldAttemptLatch = frameAvailable || (allowRecoveryWithoutCallback && !hasPresentedFrame)
        if (!shouldAttemptLatch) {
            return if (hasPresentedFrame && lastPresentedTimestampNs != Long.MIN_VALUE) {
                PresentedFrame(
                    ptsUs = Long.MIN_VALUE,
                    timestampNs = lastPresentedTimestampNs,
                    previewRequestVersion = previewRequestVersion,
                    isNewFrame = false,
                )
            } else {
                null
            }
        }
        return try {
            surfaceTexture.updateTexImage()
            surfaceTexture.getTransformMatrix(transformMatrix)
            frameAvailable = false
            latestFrameTimestampNs = surfaceTexture.timestamp
            lastPresentedTimestampNs = latestFrameTimestampNs
            hasPresentedFrame = true
            PresentedFrame(
                ptsUs = Long.MIN_VALUE,
                timestampNs = latestFrameTimestampNs,
                previewRequestVersion = previewRequestVersion,
                isNewFrame = true,
            )
        } catch (_: RuntimeException) {
            if (hasPresentedFrame && lastPresentedTimestampNs != Long.MIN_VALUE) {
                PresentedFrame(
                    ptsUs = Long.MIN_VALUE,
                    timestampNs = lastPresentedTimestampNs,
                    previewRequestVersion = previewRequestVersion,
                    isNewFrame = false,
                )
            } else {
                null
            }
        }
    }

    fun clear() {
        frameAvailable = false
        latestFrameTimestampNs = Long.MIN_VALUE
        lastPresentedTimestampNs = Long.MIN_VALUE
        hasPresentedFrame = false
    }

    fun hasPresentedFrame(): Boolean = hasPresentedFrame
}
