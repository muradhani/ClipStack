package com.example.clipstack.feature.editor

import com.example.clipstack.domain.editor.PlaybackObserver
import com.example.clipstack.domain.editor.PlaybackController
import com.example.clipstack.domain.editor.PlaybackDiagnostics
import com.example.clipstack.domain.editor.PlaybackDiagnosticsObserver
import com.example.clipstack.domain.editor.PlaybackState
import com.example.clipstack.domain.editor.TrackType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Fake [PlaybackController] for unit tests.
 * Every call is recorded so tests can assert interactions.
 */
class FakePlaybackController : PlaybackController, PlaybackObserver, PlaybackDiagnosticsObserver {

    var playing = false
    var currentPosition = 0L
    var duration = 10_000L
    var mainTrimStart = 0f
    var mainTrimEnd = 1f
    var aspectW = 9f
    var aspectH = 16f
    var gameplayPresent = false
    var subtitlesPresent = false

    /** Set by [scrubStart], consumed by [scrubEnd] — mirrors `Phase.Scrubbing`. */
    private var resumeAfterScrub = false

    val calls = mutableListOf<String>()
    private val _playbackState = MutableStateFlow(buildState())
    override val playbackState: StateFlow<PlaybackState> = _playbackState.asStateFlow()
    private val _diagnosticsState = MutableStateFlow(PlaybackDiagnostics())
    override val diagnosticsState: StateFlow<PlaybackDiagnostics> = _diagnosticsState.asStateFlow()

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

    override fun seekTo(positionMs: Long, videoOnly: Boolean) {
        currentPosition = positionMs
        calls += "seekTo($positionMs, $videoOnly)"
        publish()
    }

    override fun seekPreviewTo(positionMs: Long) {
        currentPosition = positionMs
        calls += "seekPreviewTo($positionMs)"
        publish()
    }

    override fun scrubStart() {
        // Mirrors PlaybackManager: entering the scrubbing phase halts playback
        // and remembers whether it should resume when the gesture ends.
        resumeAfterScrub = playing
        playing = false
        calls += "scrubStart"
        publish()
    }

    override fun scrubMove(positionMs: Long) {
        currentPosition = positionMs
        calls += "scrubMove($positionMs)"
        publish()
    }

    override fun scrubEnd(positionMs: Long) {
        currentPosition = positionMs
        playing = resumeAfterScrub
        resumeAfterScrub = false
        calls += "scrubEnd($positionMs)"
        publish()
    }

    override fun enterTrimMode() {
        calls += "enterTrimMode"
    }

    override fun updateTrimPreview(start: Float, end: Float, anchorToStart: Boolean) {
        mainTrimStart = start
        mainTrimEnd = end
        currentPosition = ((if (anchorToStart) start else end) * duration).toLong()
        calls += "updateTrimPreview($start, $end, $anchorToStart)"
        publish()
    }

    override fun applyTrimPreview() {
        currentPosition = (mainTrimStart * duration).toLong()
        calls += "applyTrimPreview"
        publish()
    }

    override fun exitTrimMode() {
        calls += "exitTrimMode"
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

    val trackRanges = mutableMapOf<TrackType, Pair<Float, Float>>()

    override fun setTrackRangeFraction(track: TrackType, start: Float, end: Float) {
        trackRanges[track] = start to end
    }

    override fun getTrackRangeFraction(track: TrackType): Pair<Float, Float> =
        trackRanges[track] ?: (0f to 1f)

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

    private var storedSubtitles: List<com.example.clipstack.domain.Subtitle> = emptyList()
    override fun getSubtitles() = storedSubtitles
    override fun setSubtitles(subtitles: List<com.example.clipstack.domain.Subtitle>) {
        storedSubtitles = subtitles
    }

    override fun hitTestSubtitle(x: Float, y: Float): Boolean = false

    override fun getActiveSubtitlePos(): Pair<Float, Float>? = null
    override fun getActiveSubtitleSize(): Pair<Float, Float>? = null

    override fun syncPlaybackWithAudio() {
        calls += "syncPlaybackWithAudio"
        publish()
    }

    fun publish() {
        _playbackState.value = buildState()
    }

    fun publishDiagnostics(
        diagnostics: PlaybackDiagnostics = PlaybackDiagnostics(
            engineState = if (playing) "Playing" else "PausedFrame",
            isPlaying = playing,
            requestedPositionMs = currentPosition,
            surfaceAttached = true,
        ),
    ) {
        _diagnosticsState.value = diagnostics
    }

    private fun buildState() = PlaybackState(
        isPlaying = playing,
        currentTimeMs = currentPosition,
        durationMs = duration,
        hasGameplay = gameplayPresent,
        hasSubtitles = subtitlesPresent,
        aspectRatio = aspectW / aspectH,
        mainTrimStart = mainTrimStart,
        mainTrimEnd = mainTrimEnd,
    )
}
