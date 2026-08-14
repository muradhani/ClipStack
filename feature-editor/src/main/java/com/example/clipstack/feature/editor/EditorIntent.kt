package com.example.clipstack.feature.editor

import com.example.clipstack.domain.editor.TrackType

/**
 * All user actions the editor screen can emit (MVI "Intent").
 */
sealed interface EditorIntent {
    // Playback
    data object TogglePlayPause : EditorIntent
    data object SkipBack : EditorIntent
    data object SkipForward : EditorIntent

    // Progress-bar scrubbing
    data class ScrubStart(val fraction: Float, val isRelative: Boolean = true) : EditorIntent
    data class ScrubUpdate(val fraction: Float, val isRelative: Boolean = true) : EditorIntent
    data object ScrubEnd : EditorIntent

    // Undo / redo
    data object Undo : EditorIntent
    data object Redo : EditorIntent

    // Aspect Ratio
    data class UpdateAspectRatio(val width: Float, val height: Float) : EditorIntent

    // Refresh state from engine
    data object RefreshTrimState : EditorIntent

    // Timeline-track drag gestures (replaces per-track UpdateStart/End/DragEnd)
    data class TrackDragStart(
        val track: TrackType,
        val touchFraction: Float,
        val thresholdFraction: Float,
    ) : EditorIntent

    data class TrackDragUpdate(
        val track: TrackType,
        val dragFraction: Float,
    ) : EditorIntent

    data class TrackDragEnd(val track: TrackType) : EditorIntent

    // Subtitle transformation
    data object SubtitleTransformStart : EditorIntent
    data class SubtitleTransform(val deltaX: Float, val deltaY: Float, val scaleFactor: Float) : EditorIntent
    data object SubtitleTransformEnd : EditorIntent

    // Trim Mode
    data object ApplyTrim : EditorIntent
    data class SetTrimMode(val enabled: Boolean) : EditorIntent
    data class UpdateTrimPreview(val start: Float, val end: Float, val anchorToStart: Boolean) : EditorIntent
}
