package com.example.clipstack.domain.editor

/**
 * Domain port for playback operations.
 *
 * Abstracts the rendering engine so domain use-cases and ViewModels
 * can be unit-tested with a simple fake.
 */
interface PlaybackController {
    fun play()
    fun playFrom(positionMs: Long)
    fun pause()
    fun seekTo(positionMs: Long)
    fun isPlaying(): Boolean
    fun getCurrentPositionMs(): Long
    fun getDurationMs(): Long

    fun setMainTrimFraction(start: Float, end: Float)

    fun hasGameplayVideo(): Boolean
    fun hasSubtitles(): Boolean
}
