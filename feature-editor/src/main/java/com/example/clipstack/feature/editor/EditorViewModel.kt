package com.example.clipstack.feature.editor

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.clipstack.core.renderer.VideoEngine
import com.example.clipstack.domain.editor.PlaybackController
import com.example.clipstack.domain.editor.UndoRedoManager
import com.example.clipstack.domain.usecase.ScrubTimelineUseCase
import com.example.clipstack.domain.usecase.SeekPlaybackUseCase
import com.example.clipstack.domain.usecase.TogglePlayPauseUseCase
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
    private val undoRedoManager: UndoRedoManager<com.example.clipstack.domain.editor.TrimSnapshot>,
) : ViewModel() {

    private val _uiState = MutableStateFlow(EditorUiState())
    val uiState: StateFlow<EditorUiState> = _uiState.asStateFlow()

    init {
        startPlaybackPolling()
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

            is EditorIntent.UpdateMainStart -> reduce { copy(mainStart = intent.fraction) }
            is EditorIntent.UpdateMainEnd   -> reduce { copy(mainEnd = intent.fraction) }
            is EditorIntent.MainTrimDragEnd -> handleMainTrimDragEnd(intent.start, intent.end)

            is EditorIntent.UpdateGameStart -> reduce { copy(gameStart = intent.fraction) }
            is EditorIntent.UpdateGameEnd   -> reduce { copy(gameEnd = intent.fraction) }
            is EditorIntent.GameTrimDragEnd -> handleGameTrimDragEnd(intent.start)

            is EditorIntent.UpdateSubStart -> reduce { copy(subStart = intent.fraction) }
            is EditorIntent.UpdateSubEnd   -> reduce { copy(subEnd = intent.fraction) }
            EditorIntent.SubTrimDragEnd    -> saveSnapshot()
        }
    }

    // ── Playback polling ─────────────────────────────────────────────

    private fun startPlaybackPolling() {
        viewModelScope.launch {
            var frameCount = 0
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
                if (++frameCount % 30 == 0) {
                    reduce {
                        copy(
                            hasGameplay = playbackController.hasGameplayVideo(),
                            hasSubs = playbackController.hasSubtitles(),
                        )
                    }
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

    private fun handleMainTrimDragEnd(start: Float, end: Float) {
        saveSnapshot()
        val result = updateTrim.applyMainTrim(start, end, _uiState.value.durationMs)
        reduce { copy(mainStart = start, mainEnd = end, progress = result.progress, currentTimeMs = result.positionMs) }
    }

    private fun handleGameTrimDragEnd(start: Float) {
        saveSnapshot()
        val result = updateTrim.seekToFraction(start, _uiState.value.durationMs)
        reduce { copy(progress = result.progress, currentTimeMs = result.positionMs) }
    }

    // ── Helpers ──────────────────────────────────────────────────────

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
                        undoRedoManager = UndoRedoManager(),
                    ) as T
                }
            }
    }
}
