package com.example.clipstack.feature.editor

import com.example.clipstack.domain.editor.PlaybackObserver
import com.example.clipstack.domain.editor.PlaybackState
import com.example.clipstack.domain.editor.PlaybackController
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Fake [PlaybackController] for unit tests.
 * Every call is recorded so tests can assert interactions.
 */
class FakePlaybackController : PlaybackController, PlaybackObserver {

    var playing = false
    var currentPosition = 0L
    var duration = 10_000L
    var mainTrimStart = 0f
    var mainTrimEnd = 1f
    var gameplayPresent = false
    var subtitlesPresent = false

    val calls = mutableListOf<String>()
    private val _playbackState = MutableStateFlow(buildState())
    override val playbackState: StateFlow<PlaybackState> = _playbackState.asStateFlow()

    override fun play() {
        playing = true
        calls += "play"
        publish()
    }

    override fun playFrom(positionMs: Long) {
        playing = true
        currentPosition = positionMs
        calls += "playFrom($positionMs)"
        publish()
    }

    override fun pause() {
        playing = false
        calls += "pause"
        publish()
    }

    override fun seekTo(positionMs: Long) {
        currentPosition = positionMs
        calls += "seekTo($positionMs)"
        publish()
    }

    override fun isPlaying(): Boolean = playing

    override fun getCurrentPositionMs(): Long = currentPosition

    override fun getDurationMs(): Long = duration

    override fun setMainTrimFraction(start: Float, end: Float) {
        mainTrimStart = start
        mainTrimEnd = end
        calls += "setMainTrimFraction($start, $end)"
        publish()
    }

    override fun hasGameplayVideo(): Boolean = gameplayPresent

    override fun hasSubtitles(): Boolean = subtitlesPresent

    fun publish() {
        _playbackState.value = buildState()
    }

    private fun buildState() = PlaybackState(
        isPlaying = playing,
        currentTimeMs = currentPosition,
        durationMs = duration,
        hasGameplay = gameplayPresent,
        hasSubtitles = subtitlesPresent,
    )
}
