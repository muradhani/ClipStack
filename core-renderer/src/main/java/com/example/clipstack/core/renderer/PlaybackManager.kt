package com.example.clipstack.core.renderer

import android.media.MediaPlayer
import android.os.Handler
import com.example.clipstack.domain.editor.PlaybackState
import com.example.clipstack.domain.editor.PreviewMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Single owner of all playback state: play/pause/seek/scrub/trim.
 *
 * Replaces: PlaybackRuntimeState, PlaybackEngineState, PlaybackTransitionReducer,
 * TrimPlaybackPolicy, TrimSessionController, TrimSession, RenderFrameCoordinator,
 * PreviewFrameState, PlaybackStatePublisher.
 */
internal class PlaybackManager(
    private val clock: PlaybackClock,
    private val audio: AudioPlaybackCoordinator,
    private val mainHandler: Handler,
    private val requestGlRender: () -> Unit,
    private val flushDecoders: (positionUs: Long) -> Unit,
) {
    // ─── State ─────────────────────────────────────────────────────

    private sealed interface Phase {
        data class Playing(val looping: Boolean) : Phase
        data class Paused(val positionMs: Long) : Phase
        data class Scrubbing(val resumeOnEnd: Boolean) : Phase
    }

    @Volatile private var phase: Phase = Phase.Paused(0L)
    @Volatile private var durationMs: Long = 0L
    private var surfaceAttached: Boolean = false

    // Trim: committed range + optional draft (non-null = trim mode active)
    private var trimStart: Float = 0f
    private var trimEnd: Float = 1f
    private var trimDraft: Pair<Float, Float>? = null
    private var trimAnchorToStart: Boolean = true

    // Preview versioning for decoder dedup
    private var previewVersion: Long = 0L

    // Audio sync tracking
    @Volatile private var audioSynced: Boolean = false
    private var frameSyncCounter: Int = 0

    // ─── Observable outputs ────────────────────────────────────────

    private val _renderIntent = MutableStateFlow<RenderIntent>(RenderIntent.ShowFrame(0L))
    val renderIntent: StateFlow<RenderIntent> = _renderIntent.asStateFlow()

    private val _playbackState = MutableStateFlow(PlaybackState())
    val playbackState: StateFlow<PlaybackState> = _playbackState.asStateFlow()

    // ─── Configuration ─────────────────────────────────────────────

    fun setDuration(ms: Long) { durationMs = ms }
    fun getDurationMs(): Long = durationMs

    // ─── Playback Control ──────────────────────────────────────────

    fun play(audioPlayer: MediaPlayer?, bgPlayer: MediaPlayer?) {
        val pos = resolvePlayPosition()
        clock.reset(pos)
        clock.anchor(pos)
        audioSynced = false
        phase = Phase.Playing(looping = trimDraft != null)
        previewVersion++
        _renderIntent.value = RenderIntent.PlayForward
        // Start decoder immediately so frames are produced while audio seeks
        flushDecoders(pos * 1000L)
        publishState()
        requestGlRender()

        audio.startPlayback(audioPlayer, bgPlayer, pos) {
            if (phase is Phase.Playing && !audioSynced) {
                // Audio is ready — re-anchor clock to audio time for drift correction
                clock.anchor(pos)
                audioSynced = true
                publishState()
            }
        }
    }

    fun playFrom(positionMs: Long, audioPlayer: MediaPlayer?, bgPlayer: MediaPlayer?) {
        clock.reset(positionMs)
        clock.anchor(positionMs)
        audioSynced = false
        phase = Phase.Playing(looping = trimDraft != null)
        previewVersion++
        _renderIntent.value = RenderIntent.PlayForward
        // Start decoder immediately so frames are produced while audio seeks
        flushDecoders(positionMs * 1000L)
        publishState()

        audio.startPlayback(audioPlayer, bgPlayer, positionMs) {
            if (phase is Phase.Playing && !audioSynced) {
                clock.anchor(positionMs)
                audioSynced = true
                publishState()
            }
        }
    }

    fun pause(audioPlayer: MediaPlayer?, bgPlayer: MediaPlayer?) {
        val pos = if (isPlaying()) clock.pause(durationMs) else clock.storedPositionMs()
        audio.pause(audioPlayer, bgPlayer)
        audioSynced = false
        phase = Phase.Paused(pos)
        previewVersion++
        _renderIntent.value = RenderIntent.ShowFrame(pos * 1000L)
        publishState()
        requestGlRender()
    }

    fun seekTo(positionMs: Long, audioPlayer: MediaPlayer?, videoOnly: Boolean = false) {
        clock.seekTo(positionMs, isPlaying = isPlaying())
        if (isPlaying()) {
            clock.anchor(positionMs)
        } else {
            phase = Phase.Paused(positionMs)
            previewVersion++
            _renderIntent.value = RenderIntent.ShowFrame(positionMs * 1000L)
        }
        if (!videoOnly) {
            audioPlayer?.seekTo(positionMs.toInt())
        }
        publishState()
        requestGlRender()
    }

    fun seekPreviewTo(positionMs: Long, audioPlayer: MediaPlayer?, bgPlayer: MediaPlayer?) {
        audio.pause(audioPlayer, bgPlayer)
        clock.seekTo(positionMs, isPlaying = false)
        audioSynced = false
        phase = Phase.Scrubbing(resumeOnEnd = false)
        previewVersion++
        trimAnchorToStart = trimAnchorToStart // keep current
        _renderIntent.value = RenderIntent.ShowPreview(
            positionUs = positionMs * 1000L,
            requestVersion = previewVersion,
            anchorToStart = trimAnchorToStart,
        )
        publishState()
        requestGlRender()
    }

    // ─── Scrub ─────────────────────────────────────────────────────

    fun scrubStart(isPlaying: Boolean, audioPlayer: MediaPlayer?, bgPlayer: MediaPlayer?) {
        if (isPlaying) {
            clock.pause(durationMs)
            audio.pause(audioPlayer, bgPlayer)
        }
        audioSynced = false
        phase = Phase.Scrubbing(resumeOnEnd = isPlaying)
    }

    fun scrubMove(positionMs: Long) {
        clock.seekTo(positionMs, isPlaying = false)
        previewVersion++
        _renderIntent.value = RenderIntent.ShowPreview(
            positionUs = positionMs * 1000L,
            requestVersion = previewVersion,
            anchorToStart = true,
        )
        publishState()
        requestGlRender()
    }

    fun scrubEnd(positionMs: Long, audioPlayer: MediaPlayer?, bgPlayer: MediaPlayer?) {
        val resume = (phase as? Phase.Scrubbing)?.resumeOnEnd ?: false
        if (resume) {
            playFrom(positionMs, audioPlayer, bgPlayer)
        } else {
            clock.seekTo(positionMs, isPlaying = false)
            phase = Phase.Paused(positionMs)
            previewVersion++
            _renderIntent.value = RenderIntent.ShowFrame(positionMs * 1000L)
            audioPlayer?.seekTo(positionMs.toInt())
            publishState()
            requestGlRender()
        }
    }

    // ─── Trim ──────────────────────────────────────────────────────

    fun enterTrimMode(audioPlayer: MediaPlayer?, bgPlayer: MediaPlayer?) {
        if (isPlaying()) {
            clock.pause(durationMs)
            audio.pause(audioPlayer, bgPlayer)
        }
        trimDraft = trimStart to trimEnd
        val pos = getCurrentPositionMs()
        phase = Phase.Paused(pos)
        previewVersion++
        _renderIntent.value = RenderIntent.ShowFrame(pos * 1000L)
        publishState()
        requestGlRender()
    }

    fun updateTrimDraft(start: Float, end: Float, anchorToStart: Boolean) {
        val s = start.coerceIn(0f, 1f)
        val e = end.coerceIn(0f, 1f).coerceAtLeast(s + 0.01f).coerceAtMost(1f)
        trimDraft = s to e
        trimAnchorToStart = anchorToStart
        val anchorFrac = if (anchorToStart) s else e
        val pos = (anchorFrac * durationMs).toLong()
        clock.seekTo(pos, isPlaying = false)
        previewVersion++
        _renderIntent.value = RenderIntent.ShowPreview(
            positionUs = pos * 1000L,
            requestVersion = previewVersion,
            anchorToStart = anchorToStart,
        )
        publishState()
        requestGlRender()
    }

    fun applyTrim(audioPlayer: MediaPlayer?) {
        val draft = trimDraft ?: return
        trimStart = draft.first
        trimEnd = draft.second
        trimDraft = null
        val startPos = (trimStart * durationMs).toLong()
        phase = Phase.Paused(startPos)
        seekTo(startPos, audioPlayer, videoOnly = false)
        publishState()
    }

    fun exitTrimMode(audioPlayer: MediaPlayer?) {
        trimDraft = null
        val pos = getCurrentPositionMs()
        seekTo(pos, audioPlayer, videoOnly = false)
        publishState()
    }

    fun setCommittedTrim(start: Float, end: Float) {
        trimStart = start.coerceIn(0f, 1f)
        trimEnd = end.coerceIn(0f, 1f).coerceAtLeast(trimStart + 0.01f)
        publishState()
    }

    fun getCommittedTrim(): Pair<Float, Float> = trimStart to trimEnd

    // ─── Frame Tick (called from onDrawFrame when playing) ─────────

    fun onFrameTick(audioPlayer: MediaPlayer?, bgPlayer: MediaPlayer?) {
        if (phase !is Phase.Playing) return

        // Periodic A/V drift check
        if (++frameSyncCounter % 30 == 0) {
            syncWithAudio(audioPlayer)
        }

        val pos = getCurrentPositionMs()
        val (windowStart, windowEnd) = activeTrimWindowMs()

        if (pos >= windowEnd - 20L) {
            val playing = phase as Phase.Playing
            if (playing.looping) {
                // Loop back to start
                clock.anchor(windowStart)
                audioPlayer?.seekTo(windowStart.toInt())
                bgPlayer?.pause()
                flushDecoders(windowStart * 1000L)
                previewVersion++
                publishState()
            } else {
                // Stop at end
                pause(audioPlayer, bgPlayer)
            }
        } else if (pos < windowStart - 1200L) {
            // Drifted before start — loop or stop
            val playing = phase as Phase.Playing
            if (playing.looping) {
                clock.anchor(windowStart)
                audioPlayer?.seekTo(windowStart.toInt())
                flushDecoders(windowStart * 1000L)
            } else {
                pause(audioPlayer, bgPlayer)
            }
        }
    }

    fun syncWithAudio(audioPlayer: MediaPlayer?) {
        if (!isPlaying() || !clock.isAnchored()) return
        val mediaPlayer = audioPlayer ?: return
        val audioPos = mediaPlayer.currentPosition.toLong()
        val expected = clock.currentPositionMs(durationMs, isPlaying = true)
        if (kotlin.math.abs(audioPos - expected) > 300L) {
            clock.anchor(audioPos)
        }
    }

    // ─── Surface lifecycle ─────────────────────────────────────────

    fun onSurfaceAttached() {
        surfaceAttached = true
        // Re-emit current intent to trigger a render
        val pos = getCurrentPositionMs()
        if (!isPlaying()) {
            previewVersion++
            _renderIntent.value = RenderIntent.ShowFrame(pos * 1000L)
        }
    }

    fun onSurfaceDetached() {
        surfaceAttached = false
    }

    // ─── Queries ───────────────────────────────────────────────────

    fun isPlaying(): Boolean = phase is Phase.Playing

    fun isAudioSynced(): Boolean = audioSynced

    fun getCurrentPositionMs(): Long {
        return clock.currentPositionMs(durationMs, isPlaying = isPlaying())
    }

    fun isInTrimMode(): Boolean = trimDraft != null

    // ─── Reset ─────────────────────────────────────────────────────

    fun reset() {
        phase = Phase.Paused(0L)
        clock.reset()
        trimStart = 0f
        trimEnd = 1f
        trimDraft = null
        trimAnchorToStart = true
        previewVersion = 0L
        audioSynced = false
        frameSyncCounter = 0
        durationMs = 0L
        _renderIntent.value = RenderIntent.ShowFrame(0L)
        _playbackState.value = PlaybackState()
    }

    // ─── Private helpers ───────────────────────────────────────────

    private fun resolvePlayPosition(): Long {
        val pos = clock.storedPositionMs()
        val (start, end) = activeTrimWindowMs()
        return if (pos < start || pos >= end - 100L) start else pos
    }

    private fun activeTrimWindowMs(): Pair<Long, Long> {
        val s = trimDraft?.first ?: trimStart
        val e = trimDraft?.second ?: trimEnd
        return (s * durationMs).toLong() to (e * durationMs).toLong()
    }

    private fun publishState() {
        val pos = getCurrentPositionMs()
        val draft = trimDraft
        _playbackState.value = PlaybackState(
            isPlaying = isPlaying(),
            currentTimeMs = pos,
            durationMs = durationMs,
            mainTrimStart = draft?.first ?: trimStart,
            mainTrimEnd = draft?.second ?: trimEnd,
            trimActiveHandle = when {
                draft == null -> null
                trimAnchorToStart -> "START"
                else -> "END"
            },
            isTrimLooping = isPlaying() && (phase as? Phase.Playing)?.looping == true,
        )
    }
}
