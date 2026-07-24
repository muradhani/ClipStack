package com.example.clipstack.core.renderer

import android.net.Uri
import android.view.Surface

/**
 * Interface for the core video rendering engine.
 */
interface VideoEngine {
    fun attachSurface(surface: Surface, width: Int, height: Int)
    fun detachSurface()
    fun loadVideo(uri: Uri)
    fun renderFrame()
    fun renderFrame(timestampNs: Long)
    fun release()

    // Playback control
    fun play() {}
    fun playFrom(positionMs: Long) {}
    fun pause() {}
    fun seekTo(positionMs: Long) {}
    fun isPlaying(): Boolean = false
    fun getCurrentPositionMs(): Long = 0L
    fun getDurationMs(): Long = 0L

    // Trim: fractions [0..1] of the full duration
    fun setMainTrimFraction(start: Float, end: Float) {}

    // Audio controls
    fun setVolume(volume: Float) {}

    // Track info
    fun hasGameplayVideo(): Boolean = false
    fun hasSubtitles(): Boolean = false
}
