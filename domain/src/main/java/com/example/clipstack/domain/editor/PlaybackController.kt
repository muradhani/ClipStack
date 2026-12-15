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
    fun seekTo(positionMs: Long, videoOnly: Boolean = false)
    fun seekPreviewTo(positionMs: Long)

    fun scrubStart()
    fun scrubMove(positionMs: Long)
    fun scrubEnd(positionMs: Long)

    fun enterTrimMode()
    fun updateTrimPreview(start: Float, end: Float, anchorToStart: Boolean)
    fun applyTrimPreview()
    fun exitTrimMode()
    fun isPlaying(): Boolean
    fun getCurrentPositionMs(): Long
    fun getDurationMs(): Long

    fun setMainTrimFraction(start: Float, end: Float)
    fun getMainTrimRange(): Pair<Float, Float>

    /** Visible range of the gameplay/subtitle tracks, as fractions of the main source duration. */
    fun setTrackRangeFraction(track: TrackType, start: Float, end: Float) {}
    fun getTrackRangeFraction(track: TrackType): Pair<Float, Float> = 0f to 1f

    fun getOutputAspectRatio(): Pair<Float, Float>
    fun setOutputAspectRatio(width: Float, height: Float)

    fun hasGameplayVideo(): Boolean
    fun hasSubtitles(): Boolean

    fun getSubtitles(): List<com.example.clipstack.domain.Subtitle> = emptyList()
    fun setSubtitles(subtitles: List<com.example.clipstack.domain.Subtitle>) {}

    fun updateSubtitleTransform(deltaX: Float, deltaY: Float, scaleFactor: Float)
    fun hitTestSubtitle(x: Float, y: Float): Boolean
    fun getActiveSubtitlePos(): Pair<Float, Float>?
    fun getActiveSubtitleSize(): Pair<Float, Float>?

    /**
     * Re-syncs the wall-clock position with the underlying media player.
     * Useful after surface changes or navigation to prevent A/V drift.
     */
    fun syncPlaybackWithAudio()
}
