package com.example.clipstack.domain.usecase

import com.example.clipstack.domain.editor.DragMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TrackDragUseCaseTest {

    private val useCase = TrackDragUseCase()

    // ── determineDragMode ────────────────────────────────────────────

    @Test
    fun `touch near start handle returns START mode`() {
        val mode = useCase.determineDragMode(
            touchFraction = 0.02f,
            startFraction = 0f,
            endFraction = 1f,
            thresholdFraction = 0.05f,
        )
        assertEquals(DragMode.START, mode)
    }

    @Test
    fun `touch near end handle returns END mode`() {
        val mode = useCase.determineDragMode(
            touchFraction = 0.98f,
            startFraction = 0f,
            endFraction = 1f,
            thresholdFraction = 0.05f,
        )
        assertEquals(DragMode.END, mode)
    }

    @Test
    fun `touch inside clip returns MOVE mode`() {
        val mode = useCase.determineDragMode(
            touchFraction = 0.5f,
            startFraction = 0.2f,
            endFraction = 0.8f,
            thresholdFraction = 0.05f,
        )
        assertEquals(DragMode.MOVE, mode)
    }

    @Test
    fun `touch outside clip and handles returns null`() {
        val mode = useCase.determineDragMode(
            touchFraction = 0.1f,
            startFraction = 0.3f,
            endFraction = 0.7f,
            thresholdFraction = 0.05f,
        )
        assertNull(mode)
    }

    @Test
    fun `touch closer to start than end selects START`() {
        // Touch at 0.24 — clearly closer to start (0.2) than end (0.4)
        val mode = useCase.determineDragMode(
            touchFraction = 0.24f,
            startFraction = 0.2f,
            endFraction = 0.4f,
            thresholdFraction = 0.15f,
        )
        assertEquals(DragMode.START, mode)
    }

    @Test
    fun `threshold boundary - touch at exactly threshold distance from start`() {
        // start=0.0, threshold=0.05, touch at 0.04 → distStart = 0.04 < 0.05
        val mode = useCase.determineDragMode(
            touchFraction = 0.04f,
            startFraction = 0f,
            endFraction = 1f,
            thresholdFraction = 0.05f,
        )
        assertEquals(DragMode.START, mode)
    }

    @Test
    fun `touch outside threshold returns MOVE if inside clip`() {
        // start=0.2, end=0.8, threshold=0.03, touch at 0.5 → inside clip, not near handles
        val mode = useCase.determineDragMode(
            touchFraction = 0.5f,
            startFraction = 0.2f,
            endFraction = 0.8f,
            thresholdFraction = 0.03f,
        )
        assertEquals(DragMode.MOVE, mode)
    }

    // ── computeUpdate – START mode ───────────────────────────────────

    @Test
    fun `START mode - drag fraction becomes new start`() {
        val result = useCase.computeUpdate(
            mode = DragMode.START,
            dragFraction = 0.3f,
            startFraction = 0f,
            endFraction = 1f,
            touchOffsetFraction = 0f,
        )
        assertEquals(0.3f, result.newStart, 0.001f)
        assertEquals(1f, result.newEnd, 0.001f)
    }

    @Test
    fun `START mode - clamped to end minus MIN_GAP`() {
        val result = useCase.computeUpdate(
            mode = DragMode.START,
            dragFraction = 0.9f,
            startFraction = 0f,
            endFraction = 0.8f,
            touchOffsetFraction = 0f,
        )
        assertEquals(0.8f - TrackDragUseCase.MIN_GAP, result.newStart, 0.001f)
    }

    // ── computeUpdate – END mode ─────────────────────────────────────

    @Test
    fun `END mode - drag fraction becomes new end`() {
        val result = useCase.computeUpdate(
            mode = DragMode.END,
            dragFraction = 0.7f,
            startFraction = 0f,
            endFraction = 1f,
            touchOffsetFraction = 0f,
        )
        assertEquals(0f, result.newStart, 0.001f)
        assertEquals(0.7f, result.newEnd, 0.001f)
    }

    @Test
    fun `END mode - clamped to start plus MIN_GAP`() {
        val result = useCase.computeUpdate(
            mode = DragMode.END,
            dragFraction = 0.1f,
            startFraction = 0.3f,
            endFraction = 0.8f,
            touchOffsetFraction = 0f,
        )
        assertEquals(0.3f + TrackDragUseCase.MIN_GAP, result.newEnd, 0.001f)
    }

    // ── computeUpdate – MOVE mode ────────────────────────────────────

    @Test
    fun `MOVE mode - shifts clip by offset`() {
        // clip is 0.2..0.6 (width 0.4), touch offset from start = 0.1
        // drag to 0.5 → newStart = 0.5 - 0.1 = 0.4, newEnd = 0.4 + 0.4 = 0.8
        val result = useCase.computeUpdate(
            mode = DragMode.MOVE,
            dragFraction = 0.5f,
            startFraction = 0.2f,
            endFraction = 0.6f,
            touchOffsetFraction = 0.1f,
        )
        assertEquals(0.4f, result.newStart, 0.001f)
        assertEquals(0.8f, result.newEnd, 0.001f)
    }

    @Test
    fun `MOVE mode - clamped to left edge`() {
        // clip width = 0.4, touchOffset = 0.1, drag to 0.05 → newStart = -0.05 → clamped to 0
        val result = useCase.computeUpdate(
            mode = DragMode.MOVE,
            dragFraction = 0.05f,
            startFraction = 0.2f,
            endFraction = 0.6f,
            touchOffsetFraction = 0.1f,
        )
        assertEquals(0f, result.newStart, 0.001f)
        assertEquals(0.4f, result.newEnd, 0.001f)
    }

    @Test
    fun `MOVE mode - clamped to right edge`() {
        // clip width = 0.4, touchOffset = 0.1, drag to 0.95 → newStart = 0.85 > 1-0.4=0.6 → clamped to 0.6
        val result = useCase.computeUpdate(
            mode = DragMode.MOVE,
            dragFraction = 0.95f,
            startFraction = 0.2f,
            endFraction = 0.6f,
            touchOffsetFraction = 0.1f,
        )
        assertEquals(0.6f, result.newStart, 0.001f)
        assertEquals(1f, result.newEnd, 0.001f)
    }

    @Test
    fun `MOVE mode - full-width clip cannot move`() {
        // clip width = 1.0, so newStart always 0, newEnd always 1
        val result = useCase.computeUpdate(
            mode = DragMode.MOVE,
            dragFraction = 0.7f,
            startFraction = 0f,
            endFraction = 1f,
            touchOffsetFraction = 0.5f,
        )
        assertEquals(0f, result.newStart, 0.001f)
        assertEquals(1f, result.newEnd, 0.001f)
    }
}
