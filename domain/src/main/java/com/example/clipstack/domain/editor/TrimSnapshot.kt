package com.example.clipstack.domain.editor

/**
 * Immutable snapshot of all trim positions, used by [UndoRedoManager].
 */
data class TrimSnapshot(
    val mainStart: Float,
    val mainEnd: Float,
    val gameStart: Float,
    val gameEnd: Float,
    val subStart: Float,
    val subEnd: Float,
)
