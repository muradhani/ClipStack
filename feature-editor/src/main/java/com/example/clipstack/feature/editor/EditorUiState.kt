package com.example.clipstack.feature.editor

import com.example.clipstack.domain.editor.DragMode
import com.example.clipstack.domain.editor.TrackType
import com.example.clipstack.domain.editor.TrimSnapshot

/**
 * Single immutable state for the editor screen (MVI "Model").
 */
data class EditorUiState(
    // Playback
    val isPlaying: Boolean = false,
    val progress: Float = 0f,
    val currentTimeMs: Long = 0L,
    val durationMs: Long = 0L,
    val isSeeking: Boolean = false,
    val aspectRatio: Float = 9f / 16f,
    // Trim positions (fractions 0..1)
    val mainStart: Float = 0f,
    val mainEnd: Float = 1f,
    val gameStart: Float = 0f,
    val gameEnd: Float = 1f,
    val subStart: Float = 0f,
    val subEnd: Float = 1f,
    // Track existence
    val hasGameplay: Boolean = false,
    val gameplayUri: String? = null,
    val gameplayDurationMs: Long = 0L,
    val hasSubs: Boolean = false,
    // Undo / redo
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    // Track drag session
    val isDragging: Boolean = false,
    val activeDragTrack: TrackType? = null,
    val activeDragMode: DragMode? = null,
    // Subtitle transformation state
    val isTransformingSubtitle: Boolean = false,
    val activeSubtitlePos: androidx.compose.ui.geometry.Offset? = null,
    val activeSubtitleSize: androidx.compose.ui.geometry.Size? = null,
    // Trim Mode
    val isTrimMode: Boolean = false,
    val trimActiveHandleLabel: String? = null,
    val isTrimLooping: Boolean = false,
    val diagnosticsSummary: String? = null,
) {
    val trimStartMs: Long get() = (mainStart * durationMs).toLong()
    val trimEndMs: Long get() = (mainEnd * durationMs).toLong()
    val trimDurationMs: Long get() = (trimEndMs - trimStartMs).coerceAtLeast(1L)
    val posInTrimMs: Long get() = (currentTimeMs - trimStartMs).coerceIn(0L, trimDurationMs)

    fun toTrimSnapshot() = TrimSnapshot(
        mainStart, mainEnd, gameStart, gameEnd, subStart, subEnd,
    )
}
