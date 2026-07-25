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

    override fun seekTo(positionMs: Long) {
        currentPosition = positionMs
        calls += "seekTo($positionMs)"
    }

    override fun isPlaying(): Boolean = playing

    override fun getCurrentPositionMs(): Long = currentPosition

    override fun getDurationMs(): Long = duration

    override fun setMainTrimFraction(start: Float, end: Float) {
        mainTrimStart = start
        mainTrimEnd = end
        calls += "setMainTrimFraction($start, $end)"
    }

    override fun hasGameplayVideo(): Boolean = gameplayPresent

    override fun hasSubtitles(): Boolean = subtitlesPresent
}
