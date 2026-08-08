package com.example.clipstack.feature.editor

import com.example.clipstack.domain.editor.DragMode
import com.example.clipstack.domain.editor.TrackTrimState
import com.example.clipstack.domain.editor.TrackType
import com.example.clipstack.domain.editor.TrimState
import com.example.clipstack.domain.editor.TrimSnapshot

/**
 * Single immutable state for the editor screen (MVI "Model").
 */
data class EditorUiState(
    // Playback
    val isPlaying: Boolean = false,
    val currentTimeMs: Long = 0L,
    val durationMs: Long = 0L,
    val isSeeking: Boolean = false,
    val trimState: TrimState = TrimState(),
    // Track existence
    val hasGameplay: Boolean = false,
    val hasSubs: Boolean = false,
    // Undo / redo
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    // Track drag session
    val isDragging: Boolean = false,
    val activeDragTrack: TrackType? = null,
    val activeDragMode: DragMode? = null,
) {
    val progress: Float get() = if (durationMs > 0) currentTimeMs.toFloat() / durationMs.toFloat() else 0f
    val mainTrim: TrackTrimState get() = trimState.main
    val gameplayTrim: TrackTrimState get() = trimState.gameplay
    val subtitleTrim: TrackTrimState get() = trimState.subtitles
    val trimStartMs: Long get() = (mainTrim.start * durationMs).toLong()
    val trimEndMs: Long get() = (mainTrim.end * durationMs).toLong()
    val trimDurationMs: Long get() = (trimEndMs - trimStartMs).coerceAtLeast(1L)
    val posInTrimMs: Long get() = (currentTimeMs - trimStartMs).coerceIn(0L, trimDurationMs)

    fun toTrimSnapshot(): TrimSnapshot = trimState.toSnapshot()
}
