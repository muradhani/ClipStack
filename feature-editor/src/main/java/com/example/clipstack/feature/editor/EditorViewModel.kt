package com.example.clipstack.feature.editor

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.clipstack.core.renderer.VideoEngine
import com.example.clipstack.domain.editor.DragMode
import com.example.clipstack.domain.editor.PlaybackDiagnosticsObserver
import com.example.clipstack.domain.editor.PlaybackObserver
import com.example.clipstack.domain.editor.PlaybackController
import com.example.clipstack.domain.editor.TrackType
import com.example.clipstack.domain.editor.UndoRedoManager
import com.example.clipstack.domain.usecase.TrackDragUseCase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class EditorViewModel(
    private val playbackController: PlaybackController,
    private val playbackStateSource: PlaybackStateSource,
    private val trackDrag: TrackDragUseCase,
    private val undoRedoManager: UndoRedoManager<com.example.clipstack.domain.editor.TrimSnapshot>,
) : ViewModel() {

    private val _uiState = MutableStateFlow(EditorUiState())
    val uiState: StateFlow<EditorUiState> = _uiState.asStateFlow()

    /** Offset between touch point and start handle at drag start (for MOVE mode). */
    private var dragTouchOffset: Float = 0f

    private var pendingSubtitleSnapshot: com.example.clipstack.domain.editor.TrimSnapshot? = null

    /** Pre-drag state of a track; committed to the undo stack only once the drag changes something. */
    /** Committed trim when trim mode was entered; the draft is edited relative to it. */
    private var trimBaseline: Pair<Float, Float> = 0f to 1f

    private var pendingTrackSnapshot: com.example.clipstack.domain.editor.TrimSnapshot? = null

    init {
        initializeState()
        observePlaybackState()
    }

    private fun initializeState() {
        val (w, h) = playbackController.getOutputAspectRatio()
        val (gs, ge) = playbackController.getTrackRangeFraction(TrackType.GAME)
        val (ss, se) = playbackController.getTrackRangeFraction(TrackType.SUB)
        reduce { copy(aspectRatio = w / h, gameStart = gs, gameEnd = ge, subStart = ss, subEnd = se) }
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

            is EditorIntent.ScrubStart   -> handleScrubStart(intent.fraction, intent.isRelative)
            is EditorIntent.ScrubUpdate  -> handleScrubUpdate(intent.fraction, intent.isRelative)
            EditorIntent.ScrubEnd        -> handleScrubEnd()

            is EditorIntent.TrackDragStart  -> handleTrackDragStart(intent.track, intent.touchFraction, intent.thresholdFraction)
            is EditorIntent.TrackDragUpdate -> handleTrackDragUpdate(intent.track, intent.dragFraction)
            is EditorIntent.TrackDragEnd    -> handleTrackDragEnd(intent.track)

            is EditorIntent.SubtitleTransformStart -> handleSubtitleTransformStart()
            is EditorIntent.SubtitleTransform      -> handleSubtitleTransform(intent.deltaX, intent.deltaY, intent.scaleFactor)
            is EditorIntent.SubtitleTransformEnd   -> handleSubtitleTransformEnd()

            EditorIntent.ApplyTrim -> handleApplyTrim()
            is EditorIntent.SetTrimMode -> handleSetTrimMode(intent.enabled)
            is EditorIntent.UpdateTrimPreview -> handleUpdateTrimPreview(intent.start, intent.end, intent.anchorToStart)
        }
    }

    private fun observePlaybackState() {
        val observer: PlaybackObserver = playbackStateSource.observer ?: return
        viewModelScope.launch {
            observer.playbackState.collectLatest { playback ->
                if (!_uiState.value.isSeeking && !_uiState.value.isDragging) {
                    reduce {
                        val tStart = playback.mainTrimStart * playback.durationMs
                        val tEnd = playback.mainTrimEnd * playback.durationMs
                        val tDur = (tEnd - tStart).coerceAtLeast(1f)
                        
                        copy(
                            durationMs = playback.durationMs,
                            currentTimeMs = playback.currentTimeMs,
                            progress = if (playback.durationMs > 0) {
                                (playback.currentTimeMs - tStart).coerceIn(0f, tDur) / tDur
                            } else {
                                0f
                            },
                            isPlaying = playback.isPlaying,
                            hasGameplay = playback.hasGameplay,
                            gameplayUri = playback.gameplayUri,
                            gameplayDurationMs = playback.gameplayDurationMs,
                            hasSubs = playback.hasSubtitles,
                            aspectRatio = playback.aspectRatio,
                            mainStart = playback.mainTrimStart,
                            mainEnd = playback.mainTrimEnd,
                            trimActiveHandleLabel = when (playback.trimActiveHandle) {
                                "END" -> "Previewing end"
                                "START" -> "Previewing start"
                                else -> null
                            },
                            isTrimLooping = playback.isTrimLooping,
                            activeDragMode = when (playback.trimActiveHandle) {
                                "END" -> DragMode.END
                                "START" -> DragMode.START
                                else -> activeDragMode
                            },
                        )
                    }
                }
            }
        }
        val diagnosticsObserver = playbackController as? PlaybackDiagnosticsObserver
        if (diagnosticsObserver != null) {
            viewModelScope.launch {
                diagnosticsObserver.diagnosticsState.collectLatest { diagnostics ->
                    reduce {
                        copy(
                            diagnosticsSummary = buildString {
                                append(diagnostics.engineState)
                                append(" • req=")
                                append(diagnostics.requestedPositionMs)
                                append("ms")
                                if (diagnostics.lastPresentedTimestampNs != Long.MIN_VALUE) {
                                    append(" • presented=")
                                    append(diagnostics.lastPresentedTimestampNs)
                                }
                                if (diagnostics.trimLoopPlayback) {
                                    append(" • loop")
                                }
                            },
                        )
                    }
                }
            }
        }
    }

    // ── Intent handlers ──────────────────────────────────────────────

    private fun handleTogglePlayPause() {
        if (playbackController.isPlaying()) {
            playbackController.pause()
        } else {
            playbackController.play()
        }
        reduce { copy(isPlaying = playbackController.isPlaying()) }
    }

    private fun handleSkipBack() {
        val current = playbackController.getCurrentPositionMs()
        playbackController.seekTo((current - 5000L).coerceAtLeast(0L))
    }

    private fun handleSkipForward() {
        val current = playbackController.getCurrentPositionMs()
        val duration = playbackController.getDurationMs()
        playbackController.seekTo((current + 5000L).coerceAtMost(duration))
    }

    private fun handleScrubStart(fraction: Float, isRelative: Boolean) {
        playbackController.scrubStart()
        val s = _uiState.value
        val pos = if (isRelative) {
            (s.trimStartMs + fraction.coerceIn(0f, 1f) * s.trimDurationMs).toLong()
        } else {
            (fraction.coerceIn(0f, 1f) * s.durationMs).toLong()
        }
        
        playbackController.scrubMove(pos)
        reduce {
            copy(
                isPlaying = false,
                isSeeking = true,
                progress = if (isRelative) fraction.coerceIn(0f, 1f) else {
                    if (s.trimDurationMs > 0) (pos - s.trimStartMs).toFloat() / s.trimDurationMs else 0f
                },
                currentTimeMs = pos,
            )
        }
    }

    private fun handleScrubUpdate(fraction: Float, isRelative: Boolean) {
        val s = _uiState.value
        val pos = if (isRelative) {
            (s.trimStartMs + fraction.coerceIn(0f, 1f) * s.trimDurationMs).toLong()
        } else {
            (fraction.coerceIn(0f, 1f) * s.durationMs).toLong()
        }

        playbackController.scrubMove(pos)
        reduce { 
            copy(
                progress = if (isRelative) fraction.coerceIn(0f, 1f) else {
                    if (s.trimDurationMs > 0) (pos - s.trimStartMs).toFloat() / s.trimDurationMs else 0f
                }, 
                currentTimeMs = pos
            ) 
        }
    }

    private fun handleScrubEnd() {
        playbackController.scrubEnd(uiState.value.currentTimeMs)
        reduce { copy(isSeeking = false, isPlaying = playbackController.isPlaying()) }
    }

    // Captions are part of a snapshot only when the entry being moved over is a caption
    // edit, so undoing a trim or track drag never reverts captions generated since.
    private fun handleUndo() {
        if (_uiState.value.isTrimMode) return
        val next = undoRedoManager.peekUndo() ?: return
        val snap = undoRedoManager.undo(currentSnapshot(next.subtitles != null)) ?: return
        applySnapshot(snap)
    }

    private fun handleRedo() {
        if (_uiState.value.isTrimMode) return
        val next = undoRedoManager.peekRedo() ?: return
        val snap = undoRedoManager.redo(currentSnapshot(next.subtitles != null)) ?: return
        applySnapshot(snap)
    }
    
    private fun applySnapshot(snap: com.example.clipstack.domain.editor.TrimSnapshot) {
        playbackController.setMainTrimFraction(snap.mainStart, snap.mainEnd)
        playbackController.applyTrimPreview()
        playbackController.setTrackRangeFraction(TrackType.GAME, snap.gameStart, snap.gameEnd)
        playbackController.setTrackRangeFraction(TrackType.SUB, snap.subStart, snap.subEnd)
        snap.subtitles?.let { playbackController.setSubtitles(it) }
        val duration = playbackController.getDurationMs()
        val pos = (snap.mainStart * duration).toLong()
        if (playbackController.isPlaying()) playbackController.playFrom(pos) else playbackController.seekTo(pos)
        reduce {
            copy(
                mainStart = snap.mainStart, mainEnd = snap.mainEnd,
                gameStart = snap.gameStart, gameEnd = snap.gameEnd,
                subStart = snap.subStart, subEnd = snap.subEnd,
                canUndo = undoRedoManager.canUndo,
                canRedo = undoRedoManager.canRedo,
                progress = if (duration > 0) pos.toFloat() / duration else 0f,
                currentTimeMs = pos,
            )
        }
    }

    private fun handleRefreshTrimState() {
        val (start, end) = playbackController.getMainTrimRange()
        val (gs, ge) = playbackController.getTrackRangeFraction(TrackType.GAME)
        val (ss, se) = playbackController.getTrackRangeFraction(TrackType.SUB)
        val pos = playbackController.getCurrentPositionMs()
        val dur = playbackController.getDurationMs()
        reduce {
            copy(
                mainStart = start,
                mainEnd = end,
                gameStart = gs, gameEnd = ge,
                subStart = ss, subEnd = se,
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
            playbackController.syncPlaybackWithAudio()
        }
    }

    private fun handleTrackDragStart(track: TrackType, touchFraction: Float, thresholdFraction: Float) {
        val s = _uiState.value
        val (start, end) = trackFractions(s, track)
        val mode = trackDrag.determineDragMode(touchFraction, start, end, thresholdFraction) ?: return

        // Trim-mode drags only edit a draft; Apply records the undo step.
        pendingTrackSnapshot = if (track == TrackType.MAIN && s.isTrimMode) null else currentSnapshot(false)
        dragTouchOffset = touchFraction - start
        reduce { copy(isDragging = true, activeDragTrack = track, activeDragMode = mode) }
    }

    private fun handleTrackDragUpdate(track: TrackType, dragFraction: Float) {
        val s = _uiState.value
        val mode = s.activeDragMode ?: return
        val (start, end) = trackFractions(s, track)

        val result = trackDrag.computeUpdate(mode, dragFraction, start, end, dragTouchOffset)
        if (result.newStart != start || result.newEnd != end) {
            pendingTrackSnapshot?.let {
                undoRedoManager.save(it)
                pendingTrackSnapshot = null
                reduce { copy(canUndo = undoRedoManager.canUndo, canRedo = undoRedoManager.canRedo) }
            }
        }
        reduce { applyTrackFractions(track, result.newStart, result.newEnd) }
        if (track != TrackType.MAIN) {
            playbackController.setTrackRangeFraction(track, result.newStart, result.newEnd)
        }
    }

    private fun handleTrackDragEnd(track: TrackType) {
        pendingTrackSnapshot = null
        reduce { copy(isDragging = false, activeDragTrack = null, activeDragMode = null) }
    }

    private fun handleSubtitleTransformStart() {
        pendingSubtitleSnapshot = currentSnapshot(includeSubtitles = true)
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
        // Recorded on the first real change so a plain tap leaves no no-op undo step.
        pendingSubtitleSnapshot?.let {
            undoRedoManager.save(it)
            pendingSubtitleSnapshot = null
            reduce { copy(canUndo = undoRedoManager.canUndo, canRedo = undoRedoManager.canRedo) }
        }
        playbackController.updateSubtitleTransform(deltaX, deltaY, scaleFactor)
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
        pendingSubtitleSnapshot = null
        reduce { copy(isTransformingSubtitle = false, activeSubtitlePos = null, activeSubtitleSize = null) }
    }

    private fun handleApplyTrim() {
        val state = _uiState.value
        val (committedStart, committedEnd) = trimBaseline
        if (state.mainStart != committedStart || state.mainEnd != committedEnd) {
            undoRedoManager.save(
                currentSnapshot(false).copy(mainStart = committedStart, mainEnd = committedEnd),
            )
        }
        playbackController.setMainTrimFraction(state.mainStart, state.mainEnd)
        playbackController.applyTrimPreview()
        
        val pos = (state.mainStart * state.durationMs).toLong()
        reduce {
            copy(
                isTrimMode = false,
                canUndo = undoRedoManager.canUndo,
                canRedo = undoRedoManager.canRedo,
                progress = if (state.durationMs > 0) pos.toFloat() / state.durationMs else 0f,
                currentTimeMs = pos,
                isDragging = false,
                activeDragTrack = null,
                activeDragMode = null,
            )
        }
        handleRefreshTrimState()
    }

    private fun handleUpdateTrimPreview(start: Float, end: Float, anchorToStart: Boolean) {
        val (s, e) = TrackDragUseCase.clampRange(start, end)
        playbackController.updateTrimPreview(s, e, anchorToStart)
        val duration = playbackController.getDurationMs()
        val anchorFrac = if (anchorToStart) s else e
        val pos = (anchorFrac * duration).toLong()
        reduce {
            copy(
                mainStart = s,
                mainEnd = e,
                currentTimeMs = pos,
                progress = if (duration > 0) pos.toFloat() / duration else 0f,
            )
        }
    }

    private fun handleSetTrimMode(enabled: Boolean) {
        if (enabled) {
            trimBaseline = _uiState.value.mainStart to _uiState.value.mainEnd
            playbackController.enterTrimMode()
            reduce { copy(isTrimMode = true) }
        } else {
            playbackController.exitTrimMode()
            handleRefreshTrimState()
            reduce {
                copy(
                    isTrimMode = false,
                    isDragging = false,
                    activeDragTrack = null,
                    activeDragMode = null,
                    trimActiveHandleLabel = null,
                    isTrimLooping = false,
                )
            }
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

    private fun currentSnapshot(includeSubtitles: Boolean = false) =
        _uiState.value.toTrimSnapshot().let {
            if (includeSubtitles) it.copy(subtitles = playbackController.getSubtitles()) else it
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
                        playbackStateSource = PlaybackStateSource(controller),
                        trackDrag = TrackDragUseCase(),
                        undoRedoManager = UndoRedoManager(),
                    ) as T
                }
            }
    }
}
