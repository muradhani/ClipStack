package com.example.clipstack.feature.editor

import com.example.clipstack.domain.editor.PlaybackController

/**
 * Fake [PlaybackController] for unit tests.
 * Every call is recorded so tests can assert interactions.
 */
class FakePlaybackController : PlaybackController {

    var playing = false
    var currentPosition = 0L
    var duration = 10_000L
    var mainTrimStart = 0f
    var mainTrimEnd = 1f
    var aspectW = 9f
    var aspectH = 16f
    var gameplayPresent = false
    var subtitlesPresent = false

    val calls = mutableListOf<String>()

    override fun play() {
        playing = true
        calls += "play"
    }

    override fun playFrom(positionMs: Long) {
        playing = true
        currentPosition = positionMs
        calls += "playFrom($positionMs)"
    }

    override fun pause() {
        playing = false
        calls += "pause"
    }

    override fun seekTo(positionMs: Long, videoOnly: Boolean) {
        currentPosition = positionMs
        calls += "seekTo($positionMs, $videoOnly)"
    }

    override fun isPlaying(): Boolean = playing

    override fun getCurrentPositionMs(): Long = currentPosition

    override fun getDurationMs(): Long = duration

    override fun setMainTrimFraction(start: Float, end: Float) {
        mainTrimStart = start
        mainTrimEnd = end
        calls += "setMainTrimFraction($start, $end)"
    }

    override fun getMainTrimRange(): Pair<Float, Float> = mainTrimStart to mainTrimEnd

    override fun getOutputAspectRatio(): Pair<Float, Float> = aspectW to aspectH

    override fun setOutputAspectRatio(width: Float, height: Float) {
        aspectW = width
        aspectH = height
        calls += "setOutputAspectRatio($width, $height)"
    }

    override fun hasGameplayVideo(): Boolean = gameplayPresent

    override fun hasSubtitles(): Boolean = subtitlesPresent

    override fun updateSubtitleTransform(deltaX: Float, deltaY: Float, scaleFactor: Float) {
        calls += "updateSubtitleTransform($deltaX, $deltaY, $scaleFactor)"
    }

    override fun hitTestSubtitle(x: Float, y: Float): Boolean = false

    override fun getActiveSubtitlePos(): Pair<Float, Float>? = null
    override fun getActiveSubtitleSize(): Pair<Float, Float>? = null

    override fun syncPlaybackWithAudio() {
        calls += "syncPlaybackWithAudio"
    }
}
