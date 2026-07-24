package com.example.clipstack.core.renderer

import android.net.Uri
import android.view.Surface

/**
 * Interface for the core video rendering engine.
 */
interface VideoEngine {
    /**
     * Attaches a surface to render onto (e.g. from SurfaceView or MediaCodec).
     */
    fun attachSurface(surface: Surface, width: Int, height: Int)

    /**
     * Detaches the current surface.
     */
    fun detachSurface()

    /**
     * Loads a video file for playback/rendering.
     */
    fun loadVideo(uri: Uri)

    /**
     * Renders a single frame.
     */
    fun renderFrame()

    /**
     * Renders a single frame with a specific presentation timestamp (for export).
     */
    fun renderFrame(timestampNs: Long)

    /**
     * Releases all resources.
     */
    fun release()
}
