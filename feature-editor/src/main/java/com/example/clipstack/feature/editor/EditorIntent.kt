package com.example.clipstack.feature.editor

/**
 * All user actions the editor screen can emit (MVI "Intent").
 */
sealed interface EditorIntent {
    // Playback
    data object TogglePlayPause : EditorIntent
    data object SkipBack : EditorIntent
    data object SkipForward : EditorIntent

    // Progress-bar scrubbing
    data class ScrubStart(val fraction: Float) : EditorIntent
    data class ScrubUpdate(val fraction: Float) : EditorIntent
    data object ScrubEnd : EditorIntent

    // Undo / redo
    data object Undo : EditorIntent
    data object Redo : EditorIntent

    // Main-video trim
    data class UpdateMainStart(val fraction: Float) : EditorIntent
    data class UpdateMainEnd(val fraction: Float) : EditorIntent
    data class MainTrimDragEnd(val start: Float, val end: Float) : EditorIntent

    // Gameplay trim
    data class UpdateGameStart(val fraction: Float) : EditorIntent
    data class UpdateGameEnd(val fraction: Float) : EditorIntent
    data class GameTrimDragEnd(val start: Float) : EditorIntent

    // Subtitle trim
    data class UpdateSubStart(val fraction: Float) : EditorIntent
    data class UpdateSubEnd(val fraction: Float) : EditorIntent
    data object SubTrimDragEnd : EditorIntent
}
