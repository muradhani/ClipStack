package com.example.clipstack.domain.editor

/**
 * Identifies which timeline track is being dragged.
 */
enum class TrackType { MAIN, GAME, SUB }

/**
 * Identifies how the user is interacting with a timeline track handle.
 */
enum class DragMode { START, END, MOVE }

/**
 * Result of a drag update computation.
 */
data class DragResult(val newStart: Float, val newEnd: Float)
