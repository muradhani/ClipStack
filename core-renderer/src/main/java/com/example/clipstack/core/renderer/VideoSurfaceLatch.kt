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
        // Strategy:
        // - If frameAvailable==true: definitely have a new frame, call updateTexImage()
        // - If allowRecoveryWithoutCallback==true: attempt updateTexImage() to drain queue
        //   This is needed for:
        //   1. First frame (test case)
        //   2. Continuous playback (prevent buffer exhaustion)
        //   3. Preview/scrubbing (get the seeked frame)
        // - Otherwise: return last frame if available, or null
        val shouldAttemptUpdate = frameAvailable || allowRecoveryWithoutCallback
        
        if (!shouldAttemptUpdate) {
            // No callback and recovery not allowed - return last frame if available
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
            val wasNewFrame = frameAvailable
            frameAvailable = false
            latestFrameTimestampNs = surfaceTexture.timestamp
            lastPresentedTimestampNs = latestFrameTimestampNs
            hasPresentedFrame = true
            PresentedFrame(
                ptsUs = Long.MIN_VALUE,
                timestampNs = latestFrameTimestampNs,
                previewRequestVersion = previewRequestVersion,
                isNewFrame = wasNewFrame,
            )
        } catch (_: RuntimeException) {
            // updateTexImage() throws when no frame is available
            // This is expected during scrubbing (frame not ready yet) or when queue is empty
            // Return last frame to keep display stable, or null if never presented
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
