package com.example.clipstack.core.renderer

internal class VideoSurfaceLatch {
    @Volatile
    private var frameAvailable = false
    private var latestFrameTimestampNs = Long.MIN_VALUE
    internal var lastPresentedTimestampNs = Long.MIN_VALUE
        private set
    private var hasPresentedFrame = false

    fun onFrameAvailable(timestampNs: Long) {
        frameAvailable = true
        latestFrameTimestampNs = timestampNs
    }

    fun latch(
        surfaceTexture: SurfaceTextureAdapter,
        allowRecoveryWithoutCallback: Boolean,
        transformMatrix: FloatArray,
    ): Boolean {
        // Strategy:
        // - If frameAvailable==true: definitely have a new frame, call updateTexImage()
        // - If allowRecoveryWithoutCallback==true: attempt updateTexImage() to drain queue
        //   This is needed for:
        //   1. First frame (test case)
        //   2. Continuous playback (prevent buffer exhaustion)
        //   3. Preview/scrubbing (get the seeked frame)
        // - Otherwise: return last frame if available, or false
        val shouldAttemptUpdate = frameAvailable || allowRecoveryWithoutCallback
        
        if (shouldAttemptUpdate) {
            try {
                surfaceTexture.updateTexImage()
                surfaceTexture.getTransformMatrix(transformMatrix)
                frameAvailable = false
                latestFrameTimestampNs = surfaceTexture.timestamp
                lastPresentedTimestampNs = latestFrameTimestampNs
                hasPresentedFrame = true
            } catch (_: RuntimeException) {
                // updateTexImage() throws when no frame is available
                // This is expected during scrubbing (frame not ready yet) or when queue is empty
                // Keep display stable if we have a previous frame
            }
        }
        
        return hasPresentedFrame && lastPresentedTimestampNs != Long.MIN_VALUE
    }

    fun clear() {
        frameAvailable = false
        latestFrameTimestampNs = Long.MIN_VALUE
        lastPresentedTimestampNs = Long.MIN_VALUE
        hasPresentedFrame = false
    }

    fun hasPresentedFrame(): Boolean = hasPresentedFrame

    fun isFrameAvailable(): Boolean = frameAvailable
}
