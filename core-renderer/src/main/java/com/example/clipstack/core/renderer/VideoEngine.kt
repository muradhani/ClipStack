package com.example.clipstack.core.renderer

import android.net.Uri
import android.view.Surface
import com.example.clipstack.domain.editor.PlaybackController

/**
 * Interface for the core video rendering engine.
 *
 * Extends [PlaybackController] so that domain-layer use-cases can
 * operate against the lighter abstraction without depending on
 * surface / rendering details.
 */
interface VideoEngine : PlaybackController {
    // Rendering surface
    fun attachSurface(surface: Surface, width: Int, height: Int)
    fun detachSurface(surface: Surface? = null)
    fun loadVideo(uri: Uri)
    fun reset()
    fun renderFrame()
    fun renderFrame(timestampNs: Long)
    fun release()

    // PlaybackController defaults (overridden by concrete engines)
    override fun play() {}
    override fun playFrom(positionMs: Long) {}
    override fun pause() {}
    override fun seekTo(positionMs: Long, videoOnly: Boolean) {}
    override fun seekPreviewTo(positionMs: Long) {}

    override fun scrubStart() {}
    override fun scrubMove(positionMs: Long) {}
    override fun scrubEnd(positionMs: Long) {}

    override fun enterTrimMode() {}
    override fun updateTrimPreview(start: Float, end: Float, anchorToStart: Boolean) {}
    override fun applyTrimPreview() {}
    override fun exitTrimMode() {}
    override fun isPlaying(): Boolean = false
    override fun getCurrentPositionMs(): Long = 0L
    override fun getDurationMs(): Long = 0L
    override fun setMainTrimFraction(start: Float, end: Float) {}
    override fun getMainTrimRange(): Pair<Float, Float> = 0f to 1f
    override fun getOutputAspectRatio(): Pair<Float, Float>
    override fun setOutputAspectRatio(width: Float, height: Float)
    override fun hasGameplayVideo(): Boolean = false
    override fun hasSubtitles(): Boolean = false

    override fun updateSubtitleTransform(deltaX: Float, deltaY: Float, scaleFactor: Float) {}
    override fun hitTestSubtitle(x: Float, y: Float): Boolean = false
    override fun getActiveSubtitlePos(): Pair<Float, Float>? = null
    override fun getActiveSubtitleSize(): Pair<Float, Float>? = null

    override fun syncPlaybackWithAudio() {}

    // Audio (VideoEngine-only, not part of PlaybackController)
    fun setVolume(volume: Float) {}
    fun getVolume(): Float = 1f
}
