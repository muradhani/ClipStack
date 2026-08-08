package com.example.clipstack.feature.editor

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.clipstack.core.renderer.VideoEngine
import com.example.clipstack.domain.editor.DragMode
import com.example.clipstack.domain.editor.PlaybackController
import com.example.clipstack.domain.editor.TrackType
import com.example.clipstack.domain.editor.UndoRedoManager
import com.example.clipstack.domain.usecase.ScrubTimelineUseCase
import com.example.clipstack.domain.usecase.SeekPlaybackUseCase
import com.example.clipstack.domain.usecase.TogglePlayPauseUseCase
import com.example.clipstack.domain.usecase.TrackDragUseCase
import com.example.clipstack.domain.usecase.UpdateTrimUseCase
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class EditorViewModel(
    private val playbackController: PlaybackController,
    private val togglePlayPause: TogglePlayPauseUseCase,
    private val seekPlayback: SeekPlaybackUseCase,
    private val scrubTimeline: ScrubTimelineUseCase,
    private val updateTrim: UpdateTrimUseCase,
    private val trackDrag: TrackDragUseCase,
    private val undoRedoManager: UndoRedoManager<com.example.clipstack.domain.editor.TrimSnapshot>,
) : ViewModel() {

    private val _uiState = MutableStateFlow(EditorUiState())
    val uiState: StateFlow<EditorUiState> = _uiState.asStateFlow()

    /** Offset between touch point and start handle at drag start (for MOVE mode). */
    private var dragTouchOffset: Float = 0f

    init {
        startPlaybackPolling()
        initializeState()
    }

    private fun initializeState() {
        val (w, h) = playbackController.getOutputAspectRatio()
        reduce { copy(aspectRatio = w / h) }
    }

    // ── Single intent entry-point ────────────────────────────────────

    fun onIntent(intent: EditorIntent) {
        when (intent) {
            EditorIntent.TogglePlayPause -> handleTogglePlayPause()
            EditorIntent.SkipBack        -> handleSkipBack()
            EditorIntent.SkipForward     -> handleSkipForward()
            EditorIntent.Undo            -> handleUndo()
            EditorIntent.Redo            -> handleRedo()

            is EditorIntent.UpdateAspectRatio -> handleUpdateAspectRatio(intent.width, intent.height)
            EditorIntent.RefreshTrimState     -> handleRefreshTrimState()

            is EditorIntent.ScrubStart   -> handleScrubStart(intent.fraction)
            is EditorIntent.ScrubUpdate  -> handleScrubUpdate(intent.fraction)
            EditorIntent.ScrubEnd        -> handleScrubEnd()

            is EditorIntent.TrackDragStart  -> handleTrackDragStart(intent.track, intent.touchFraction, intent.thresholdFraction)
            is EditorIntent.TrackDragUpdate -> handleTrackDragUpdate(intent.track, intent.dragFraction)
            is EditorIntent.TrackDragEnd    -> handleTrackDragEnd(intent.track)

            is EditorIntent.SubtitleTransformStart -> handleSubtitleTransformStart()
            is EditorIntent.SubtitleTransform      -> handleSubtitleTransform(intent.deltaX, intent.deltaY, intent.scaleFactor)
            is EditorIntent.SubtitleTransformEnd   -> handleSubtitleTransformEnd()

            is EditorIntent.SetTrimMode -> handleSetTrimMode(intent.enabled)
        }
    }

    // ── Playback polling ─────────────────────────────────────────────

    private fun startPlaybackPolling() {
        viewModelScope.launch {
            while (isActive) {
                if (!_uiState.value.isSeeking) {
                    val dur = playbackController.getDurationMs()
                    if (dur > 0) {
                        val pos = playbackController.getCurrentPositionMs()
                        reduce {
                            copy(
                                durationMs = dur,
                                currentTimeMs = pos,
                                progress = pos.toFloat() / dur.toFloat(),
                                isPlaying = playbackController.isPlaying(),
                            )
                        }
                    } else {
                        reduce { copy(isPlaying = playbackController.isPlaying()) }
                    }
                }
                // Poll engine state frequently
                val (w, h) = playbackController.getOutputAspectRatio()
                val hasGame = playbackController.hasGameplayVideo()
                val hasSubs = playbackController.hasSubtitles()
                
                reduce {
                    var nextState = this
                    if (w > 0 && h > 0) {
                        val engineRatio = w / h
                        if (kotlin.math.abs(aspectRatio - engineRatio) > 0.01f) {
                            nextState = nextState.copy(aspectRatio = engineRatio)
                        }
                    }
                    nextState.copy(
                        hasGameplay = hasGame,
                        hasSubs = hasSubs
                    )
                }
                
                delay(33)
            }
        }
    }

    // ── Intent handlers ──────────────────────────────────────────────

    private fun handleTogglePlayPause() {
        val state = _uiState.value
        val newPlaying = togglePlayPause(state.isPlaying)
        reduce { copy(isPlaying = newPlaying) }
    }

    private fun handleSkipBack() {
        val s = _uiState.value
        seekPlayback.skipBack(s.currentTimeMs, s.isPlaying)
    }

    private fun handleSkipForward() {
        val s = _uiState.value
        seekPlayback.skipForward(s.currentTimeMs, s.durationMs, s.isPlaying)
    }

    private fun handleScrubStart(fraction: Float) {
        val s = _uiState.value
        scrubTimeline.onStart(s.isPlaying)
        val result = scrubTimeline.onUpdate(fraction, s.durationMs)
        reduce {
            copy(
                isPlaying = false,
                isSeeking = true,
                progress = result.progress,
                currentTimeMs = result.positionMs,
            )
        }
    }

    private fun handleScrubUpdate(fraction: Float) {
        val result = scrubTimeline.onUpdate(fraction, _uiState.value.durationMs)
        reduce { copy(progress = result.progress, currentTimeMs = result.positionMs) }
    }

    private fun handleScrubEnd() {
        val resumed = scrubTimeline.onEnd(_uiState.value.currentTimeMs)
        reduce { copy(isPlaying = resumed, isSeeking = false) }
    }

    private fun handleUndo() {
        val snap = undoRedoManager.undo(_uiState.value.toTrimSnapshot()) ?: return
        val result = updateTrim.applyMainTrim(snap.mainStart, snap.mainEnd, _uiState.value.durationMs)
        reduce {
            copy(
                mainStart = snap.mainStart, mainEnd = snap.mainEnd,
                gameStart = snap.gameStart, gameEnd = snap.gameEnd,
                subStart = snap.subStart, subEnd = snap.subEnd,
                canUndo = undoRedoManager.canUndo,
                canRedo = undoRedoManager.canRedo,
                progress = result.progress,
                currentTimeMs = result.positionMs,
            )
        }
    }

    private fun handleRedo() {
        val snap = undoRedoManager.redo(_uiState.value.toTrimSnapshot()) ?: return
        val result = updateTrim.applyMainTrim(snap.mainStart, snap.mainEnd, _uiState.value.durationMs)
        reduce {
            copy(
                mainStart = snap.mainStart, mainEnd = snap.mainEnd,
                gameStart = snap.gameStart, gameEnd = snap.gameEnd,
                subStart = snap.subStart, subEnd = snap.subEnd,
                canUndo = undoRedoManager.canUndo,
                canRedo = undoRedoManager.canRedo,
                progress = result.progress,
                currentTimeMs = result.positionMs,
            )
        }
    }

    private fun handleRefreshTrimState() {
        val (start, end) = playbackController.getMainTrimRange()
        val pos = playbackController.getCurrentPositionMs()
        val dur = playbackController.getDurationMs()
        reduce {
            copy(
                mainStart = start,
                mainEnd = end,
                currentTimeMs = pos,
                durationMs = dur,
                progress = if (dur > 0) pos.toFloat() / dur.toFloat() else 0f
            )
        }
    }

    private fun handleUpdateAspectRatio(width: Float, height: Float) {
        if (width > 0 && height > 0) {
            playbackController.setOutputAspectRatio(width, height)
            reduce { copy(aspectRatio = width / height) }
            // Force an immediate sync to refresh the frame
            playbackController.syncPlaybackWithAudio()
        } else {
            // Refresh from engine
            val (w, h) = playbackController.getOutputAspectRatio()
            if (w > 0 && h > 0) {
                reduce { copy(aspectRatio = w / h) }
                playbackController.syncPlaybackWithAudio()
            }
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
        val (start, end) = trackFractions(s, track)

        val result = trackDrag.computeUpdate(mode, dragFraction, start, end, dragTouchOffset)
        reduce { applyTrackFractions(track, result.newStart, result.newEnd) }
    }

    private fun handleTrackDragEnd(track: TrackType) {
        val s = _uiState.value
        val (start, end) = trackFractions(s, track)

        // Apply engine changes based on track type
        when (track) {
            TrackType.MAIN -> {
                val result = updateTrim.applyMainTrim(start, end, _uiState.value.durationMs)
                reduce { copy(progress = result.progress, currentTimeMs = result.positionMs) }
            }
            TrackType.GAME -> {
                val result = updateTrim.seekToFraction(start, _uiState.value.durationMs)
                reduce { copy(progress = result.progress, currentTimeMs = result.positionMs) }
            }
            TrackType.SUB -> { /* subtitle trim has no engine seek */ }
        }

        reduce { copy(isDragging = false, activeDragTrack = null, activeDragMode = null) }
    }

    private fun handleSubtitleTransformStart() {
        val pos = playbackController.getActiveSubtitlePos()
        val size = playbackController.getActiveSubtitleSize()
        reduce { 
            copy(
                isTransformingSubtitle = true,
                activeSubtitlePos = pos?.let { androidx.compose.ui.geometry.Offset(it.first, it.second) },
                activeSubtitleSize = size?.let { androidx.compose.ui.geometry.Size(it.first, it.second) }
            ) 
        }
    }

    private fun handleSubtitleTransform(deltaX: Float, deltaY: Float, scaleFactor: Float) {
        playbackController.updateSubtitleTransform(deltaX, deltaY, scaleFactor)
        // Refresh position for the UI overlay
        val pos = playbackController.getActiveSubtitlePos()
        val size = playbackController.getActiveSubtitleSize()
        reduce { 
            copy(
                activeSubtitlePos = pos?.let { androidx.compose.ui.geometry.Offset(it.first, it.second) },
                activeSubtitleSize = size?.let { androidx.compose.ui.geometry.Size(it.first, it.second) }
            )
        }
    }

    private fun handleSubtitleTransformEnd() {
        reduce { copy(isTransformingSubtitle = false, activeSubtitlePos = null, activeSubtitleSize = null) }
    }

    private fun handleSetTrimMode(enabled: Boolean) {
        reduce { copy(isTrimMode = enabled) }
        if (!enabled) {
            // Re-sync engine state when exiting trim mode
            handleRefreshTrimState()
        }
    }

    fun hitTestSubtitle(x: Float, y: Float): Boolean {
        return playbackController.hitTestSubtitle(x, y)
    }

    // ── Helpers ──────────────────────────────────────────────────────

    private fun trackFractions(state: EditorUiState, track: TrackType): Pair<Float, Float> =
        when (track) {
            TrackType.MAIN -> state.mainStart to state.mainEnd
            TrackType.GAME -> state.gameStart to state.gameEnd
            TrackType.SUB  -> state.subStart to state.subEnd
        }

    private fun EditorUiState.applyTrackFractions(track: TrackType, start: Float, end: Float): EditorUiState =
        when (track) {
            TrackType.MAIN -> copy(mainStart = start, mainEnd = end)
            TrackType.GAME -> copy(gameStart = start, gameEnd = end)
            TrackType.SUB  -> copy(subStart = start, subEnd = end)
        }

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
        playbackController.pause()
        playbackController.seekTo(0)
    }

    // ── Factory ──────────────────────────────────────────────────────

    companion object {
        fun factory(videoEngine: VideoEngine): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    val controller: PlaybackController = videoEngine
                    return EditorViewModel(
                        playbackController = controller,
                        togglePlayPause = TogglePlayPauseUseCase(controller),
                        seekPlayback = SeekPlaybackUseCase(controller),
                        scrubTimeline = ScrubTimelineUseCase(controller),
                        updateTrim = UpdateTrimUseCase(controller),
                        trackDrag = TrackDragUseCase(),
                        undoRedoManager = UndoRedoManager(),
                    ) as T
                }
            }
    }
}
