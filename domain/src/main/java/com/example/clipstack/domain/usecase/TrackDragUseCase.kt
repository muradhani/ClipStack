package com.example.clipstack.domain.usecase

import com.example.clipstack.domain.editor.DragMode
import com.example.clipstack.domain.editor.DragResult

/**
 * Encapsulates the pure logic for timeline-track drag gestures:
 * determining which handle was touched and computing constrained positions.
 */
class TrackDragUseCase {

    companion object {
        /** Minimum gap between start and end handles (fraction). */
        const val MIN_GAP = 0.03f

        /** Clamps a range into 0..1 keeping at least [MIN_GAP] between the handles. */
        fun clampRange(start: Float, end: Float): Pair<Float, Float> {
            val s = start.coerceIn(0f, 1f - MIN_GAP)
            val e = end.coerceIn(s + MIN_GAP, 1f)
            return s to e
        }
    }

    /**
     * Determines the drag mode based on where the user touched relative to the handles.
     *
     * @param touchFraction normalised touch X (0..1)
     * @param startFraction current start handle position
     * @param endFraction   current end handle position
     * @param thresholdFraction proximity in fraction units that counts as "on a handle"
     * @return the detected [DragMode], or null if touch is outside any interactive area
     */
    fun determineDragMode(
        touchFraction: Float,
        startFraction: Float,
        endFraction: Float,
        thresholdFraction: Float,
    ): DragMode? {
        val distStart = kotlin.math.abs(touchFraction - startFraction)
        val distEnd = kotlin.math.abs(touchFraction - endFraction)
        val insideClip = touchFraction in startFraction..endFraction

        return when {
            distStart < thresholdFraction && distStart <= distEnd -> DragMode.START
            distEnd < thresholdFraction && distEnd < distStart -> DragMode.END
            insideClip -> DragMode.MOVE
            else -> null
        }
    }

    /**
     * Computes the new start/end fractions for a drag update.
     *
     * @param mode           active drag mode
     * @param dragFraction   current drag position as fraction (0..1, already clamped)
     * @param startFraction  current start handle position
     * @param endFraction    current end handle position
     * @param touchOffsetFraction distance between drag pointer and start handle at gesture start (for MOVE mode)
     */
    fun computeUpdate(
        mode: DragMode,
        dragFraction: Float,
        startFraction: Float,
        endFraction: Float,
        touchOffsetFraction: Float,
    ): DragResult {
        return when (mode) {
            DragMode.START -> {
                val newStart = dragFraction.coerceAtMost(endFraction - MIN_GAP)
                DragResult(newStart, endFraction)
            }
            DragMode.END -> {
                val newEnd = dragFraction.coerceAtLeast(startFraction + MIN_GAP)
                DragResult(startFraction, newEnd)
            }
            DragMode.MOVE -> {
                val clipWidth = endFraction - startFraction
                val newStart = (dragFraction - touchOffsetFraction)
                    .coerceIn(0f, 1f - clipWidth)
                DragResult(newStart, newStart + clipWidth)
            }
        }
    }
}
