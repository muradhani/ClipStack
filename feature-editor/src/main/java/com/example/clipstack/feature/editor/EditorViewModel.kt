package com.example.clipstack.feature.editor

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.clipstack.core.player.PlaybackCoordinator
import com.example.clipstack.core.player.PlaybackStateSource
import com.example.clipstack.core.renderer.VideoEngine
import com.example.clipstack.domain.editor.DragMode
import com.example.clipstack.domain.editor.PlaybackObserver
import com.example.clipstack.domain.editor.PlaybackController
import com.example.clipstack.domain.editor.TrackTrimState
import com.example.clipstack.domain.editor.TrackType
import com.example.clipstack.domain.editor.TrimState
import com.example.clipstack.domain.editor.UndoRedoManager
import com.example.clipstack.domain.usecase.ApplyTrackTrimUseCase
import com.example.clipstack.domain.usecase.ScrubTimelineUseCase
import com.example.clipstack.domain.usecase.TrackDragUseCase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class EditorViewModel(
    private val playbackCoordinator: PlaybackCoordinator,
    private val playbackStateSource: PlaybackStateSource,
    private val scrubTimeline: ScrubTimelineUseCase,
    private val applyTrackTrim: ApplyTrackTrimUseCase,
    private val trackDrag: TrackDragUseCase,
    private val undoRedoManager: UndoRedoManager<com.example.clipstack.domain.editor.TrimSnapshot>,
) : ViewModel() {

    private val _uiState = MutableStateFlow(EditorUiState())
    val uiState: StateFlow<EditorUiState> = _uiState.asStateFlow()

    /** Offset between touch point and start handle at drag start (for MOVE mode). */
    private var dragTouchOffset: Float = 0f

    init {
        observePlaybackState()
    }

    // ── Single intent entry-point ────────────────────────────────────

    fun onIntent(intent: EditorIntent) {
        when (intent) {
            EditorIntent.TogglePlayPause -> handleTogglePlayPause()
            EditorIntent.SkipBack        -> handleSkipBack()
            EditorIntent.SkipForward     -> handleSkipForward()
            EditorIntent.Undo            -> handleUndo()
            EditorIntent.Redo            -> handleRedo()

            is EditorIntent.ScrubStart   -> handleScrubStart(intent.fraction)
            is EditorIntent.ScrubUpdate  -> handleScrubUpdate(intent.fraction)
            EditorIntent.ScrubEnd        -> handleScrubEnd()

            is EditorIntent.TrackDragStart  -> handleTrackDragStart(intent.track, intent.touchFraction, intent.thresholdFraction)
            is EditorIntent.TrackDragUpdate -> handleTrackDragUpdate(intent.track, intent.dragFraction)
            is EditorIntent.TrackDragEnd    -> handleTrackDragEnd(intent.track)
        }
    }

    private fun observePlaybackState() {
        val observer = playbackStateSource.observer ?: return
        viewModelScope.launch {
            observer.playbackState.collectLatest { playbackState ->
                if (!_uiState.value.isSeeking) {
                    reduce {
                        copy(
                            durationMs = playbackState.durationMs,
                            currentTimeMs = playbackState.currentTimeMs,
                            isPlaying = playbackState.isPlaying,
                            hasGameplay = playbackState.hasGameplay,
                            hasSubs = playbackState.hasSubtitles,
                        )
                    }
                }
            }
        }
    }

    // ── Intent handlers ──────────────────────────────────────────────

    private fun handleTogglePlayPause() {
        val state = _uiState.value
        val newPlaying = playbackCoordinator.togglePlayPause(state.isPlaying)
        reduce { copy(isPlaying = newPlaying) }
    }

    private fun handleSkipBack() {
        val s = _uiState.value
        playbackCoordinator.skipBack(s.currentTimeMs, s.isPlaying)
    }

    private fun handleSkipForward() {
        val s = _uiState.value
        playbackCoordinator.skipForward(s.currentTimeMs, s.durationMs, s.isPlaying)
    }

    private fun handleScrubStart(fraction: Float) {
        val s = _uiState.value
        scrubTimeline.onStart(s.isPlaying)
        val result = scrubTimeline.onUpdate(fraction, s.durationMs)
        reduce {
            copy(
                isPlaying = false,
                isSeeking = true,
                currentTimeMs = result.positionMs,
            )
        }
    }

    private fun handleScrubUpdate(fraction: Float) {
        val result = scrubTimeline.onUpdate(fraction, _uiState.value.durationMs)
        reduce { copy(currentTimeMs = result.positionMs) }
    }

    private fun handleScrubEnd() {
        val resumed = scrubTimeline.onEnd(_uiState.value.currentTimeMs)
        reduce { copy(isPlaying = resumed, isSeeking = false) }
    }

    private fun handleUndo() {
        val snap = undoRedoManager.undo(_uiState.value.toTrimSnapshot()) ?: return
        val trimState = TrimState.fromSnapshot(snap)
        val result = applyTrackTrim.apply(trimState, TrackType.MAIN, _uiState.value.durationMs)
        reduce {
            copy(
                trimState = result.trimState,
                canUndo = undoRedoManager.canUndo,
                canRedo = undoRedoManager.canRedo,
                currentTimeMs = result.positionMs ?: currentTimeMs,
            )
        }
    }

    private fun handleRedo() {
        val snap = undoRedoManager.redo(_uiState.value.toTrimSnapshot()) ?: return
        val trimState = TrimState.fromSnapshot(snap)
        val result = applyTrackTrim.apply(trimState, TrackType.MAIN, _uiState.value.durationMs)
        reduce {
            copy(
                trimState = result.trimState,
                canUndo = undoRedoManager.canUndo,
                canRedo = undoRedoManager.canRedo,
                currentTimeMs = result.positionMs ?: currentTimeMs,
            )
        }
    }

    // ── Track drag ───────────────────────────────────────────────────

    private fun handleTrackDragStart(track: TrackType, touchFraction: Float, thresholdFraction: Float) {
        val s = _uiState.value
        val (start, end) = trackFractions(s, track)

        val mode = trackDrag.determineDragMode(touchFraction, start, end, thresholdFraction) ?: return

        // Save pre-drag snapshot for undo BEFORE any updates modify fractions
        saveSnapshot()
        dragTouchOffset = touchFraction - start
        reduce { copy(isDragging = true, activeDragTrack = track, activeDragMode = mode) }
    }

    private fun handleTrackDragUpdate(track: TrackType, dragFraction: Float) {
        val s = _uiState.value
        val mode = s.activeDragMode ?: return
        val trim = s.trimState.track(track)

        val result = trackDrag.computeUpdate(mode, dragFraction, trim.start, trim.end, dragTouchOffset)
        reduce {
            copy(
                trimState = trimState.update(track, TrackTrimState(result.newStart, result.newEnd)),
            )
        }
    }

    private fun handleTrackDragEnd(track: TrackType) {
        val s = _uiState.value
        val result = applyTrackTrim.apply(s.trimState, track, s.durationMs)

        reduce {
            copy(
                trimState = result.trimState,
                currentTimeMs = result.positionMs ?: currentTimeMs,
                isDragging = false,
                activeDragTrack = null,
                activeDragMode = null,
            )
        }
    }

    // ── Helpers ──────────────────────────────────────────────────────

    private fun trackFractions(state: EditorUiState, track: TrackType): Pair<Float, Float> =
        state.trimState.track(track).let { it.start to it.end }

    private inline fun reduce(transform: EditorUiState.() -> EditorUiState) {
        _uiState.update(transform)
    }

    private fun saveSnapshot() {
        undoRedoManager.save(_uiState.value.toTrimSnapshot())
        reduce { copy(canUndo = undoRedoManager.canUndo, canRedo = undoRedoManager.canRedo) }
    }

    // ── Lifecycle ────────────────────────────────────────────────────

    override fun onCleared() {
        super.onCleared()
        playbackCoordinator.stopAndReset()
    }

    // ── Factory ──────────────────────────────────────────────────────

    companion object {
        fun factory(videoEngine: VideoEngine): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    val controller: PlaybackController = videoEngine
                    val stateSource = PlaybackStateSource(controller)
                    return EditorViewModel(
                        playbackCoordinator = PlaybackCoordinator(controller),
                        playbackStateSource = stateSource,
                        scrubTimeline = ScrubTimelineUseCase(controller),
                        applyTrackTrim = ApplyTrackTrimUseCase(controller),
                        trackDrag = TrackDragUseCase(),
                        undoRedoManager = UndoRedoManager(),
                    ) as T
                }
            }
    }
}
