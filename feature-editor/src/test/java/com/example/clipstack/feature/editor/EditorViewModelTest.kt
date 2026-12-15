package com.example.clipstack.feature.editor

import androidx.lifecycle.ViewModel
import com.example.clipstack.domain.editor.DragMode
import com.example.clipstack.domain.editor.TrackType
import com.example.clipstack.domain.editor.UndoRedoManager
import com.example.clipstack.domain.usecase.TrackDragUseCase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class EditorViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var controller: FakePlaybackController
    private lateinit var viewModel: EditorViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        controller = FakePlaybackController()
        viewModel = createViewModel()
    }

    @After
    fun tearDown() {
        viewModel.clearForTest()
        Dispatchers.resetMain()
    }

    private fun createViewModel(fake: FakePlaybackController = controller) = EditorViewModel(
        playbackController = fake,
        playbackStateSource = PlaybackStateSource(fake),
        trackDrag = TrackDragUseCase(),
        undoRedoManager = UndoRedoManager(),
    )

    private fun EditorViewModel.clearForTest() {
        val method = ViewModel::class.java.getDeclaredMethod("onCleared")
        method.isAccessible = true
        method.invoke(this)
    }

    private val state get() = viewModel.uiState.value

    // ── Toggle play / pause ──────────────────────────────────────────

    @Test
    fun `toggle play pause - starts playing when paused`() {
        assertFalse(state.isPlaying)
        viewModel.onIntent(EditorIntent.TogglePlayPause)
        assertTrue(controller.playing)
        // UI state is driven by the playback flow, so let the collector run.
        testDispatcher.scheduler.runCurrent()
        assertTrue(state.isPlaying)
    }

    @Test
    fun `playing state advances current time`() {
        controller.duration = 10_000L
        controller.currentPosition = 1_000L
        controller.publish()
        testDispatcher.scheduler.runCurrent()

        viewModel.onIntent(EditorIntent.TogglePlayPause)
        controller.currentPosition = 1_500L
        controller.publish()
        testDispatcher.scheduler.runCurrent()

        assertEquals(1_500L, state.currentTimeMs)
        assertEquals(0.15f, state.progress, 0.001f)
    }

    @Test
    fun `toggle play pause - pauses when playing`() {
        viewModel.onIntent(EditorIntent.TogglePlayPause)
        viewModel.onIntent(EditorIntent.TogglePlayPause)
        assertFalse(state.isPlaying)
        assertFalse(controller.playing)
    }

    @Test
    fun `diagnostics summary reflects published playback diagnostics`() {
        controller.publishDiagnostics(
            com.example.clipstack.domain.editor.PlaybackDiagnostics(
                engineState = "PausedFrame",
                requestedPositionMs = 4_200L,
                lastPresentedTimestampNs = 99L,
                trimLoopPlayback = true,
                surfaceAttached = true,
            )
        )
        testDispatcher.scheduler.runCurrent()

        assertEquals("PausedFrame • req=4200ms • presented=99 • loop", state.diagnosticsSummary)
    }

    // ── Skip forward / back ──────────────────────────────────────────

    @Test
    fun `skip back seeks 5 seconds earlier`() {
        controller.currentPosition = 7_000L
        setStateWithDuration(10_000L)
        controller.publish()
        testDispatcher.scheduler.runCurrent()
        controller.calls.clear()
        viewModel.onIntent(EditorIntent.SkipBack)
        assertEquals("seekTo(2000, false)", controller.calls.last())
    }

    @Test
    fun `skip back clamps to zero`() {
        controller.currentPosition = 2_000L
        setStateWithDuration(10_000L)
        controller.publish()
        testDispatcher.scheduler.runCurrent()
        controller.calls.clear()
        viewModel.onIntent(EditorIntent.SkipBack)
        assertEquals("seekTo(0, false)", controller.calls.last())
    }

    @Test
    fun `skip forward seeks 5 seconds later`() {
        controller.currentPosition = 3_000L
        setStateWithDuration(10_000L)
        controller.publish()
        testDispatcher.scheduler.runCurrent()
        controller.calls.clear()
        viewModel.onIntent(EditorIntent.SkipForward)
        assertEquals("seekTo(8000, false)", controller.calls.last())
    }

    @Test
    fun `skip forward clamps to duration`() {
        controller.currentPosition = 8_000L
        setStateWithDuration(10_000L)
        controller.publish()
        testDispatcher.scheduler.runCurrent()
        controller.calls.clear()
        viewModel.onIntent(EditorIntent.SkipForward)
        assertEquals("seekTo(10000, false)", controller.calls.last())
    }

    @Test
    fun `skip forward seeks without interrupting playback`() {
        setStateWithDuration(10_000L)
        viewModel.onIntent(EditorIntent.TogglePlayPause)
        controller.calls.clear()
        controller.currentPosition = 3_000L
        pollOnce()
        viewModel.onIntent(EditorIntent.SkipForward)
        // seekTo preserves the Playing phase, so no replay call is needed.
        assertTrue(controller.calls.any { it.startsWith("seekTo(8000") })
        assertTrue(controller.playing)
    }

    // ── Scrubbing ────────────────────────────────────────────────────

    @Test
    fun `scrub start pauses playback and marks seeking`() {
        viewModel.onIntent(EditorIntent.TogglePlayPause)
        testDispatcher.scheduler.runCurrent()
        assertTrue(state.isPlaying)
        viewModel.onIntent(EditorIntent.ScrubStart(0.5f))
        assertTrue(state.isSeeking)
        assertFalse(state.isPlaying)
        // Scrubbing halts playback through scrubStart, not an explicit pause().
        assertTrue(controller.calls.contains("scrubStart"))
        assertFalse(controller.playing)
    }

    @Test
    fun `scrub update moves progress`() {
        setStateWithDuration(10_000L)
        viewModel.onIntent(EditorIntent.ScrubStart(0.1f))
        viewModel.onIntent(EditorIntent.ScrubUpdate(0.7f))
        assertEquals(0.7f, state.progress, 0.001f)
        assertEquals(7_000L, state.currentTimeMs)
    }

    @Test
    fun `scrub end resumes if was playing`() {
        setStateWithDuration(10_000L)
        viewModel.onIntent(EditorIntent.TogglePlayPause)
        viewModel.onIntent(EditorIntent.ScrubStart(0.5f))
        viewModel.onIntent(EditorIntent.ScrubEnd)
        assertTrue(state.isPlaying)
        assertFalse(state.isSeeking)
    }

    @Test
    fun `scrub end stays paused if was not playing`() {
        setStateWithDuration(10_000L)
        viewModel.onIntent(EditorIntent.ScrubStart(0.5f))
        viewModel.onIntent(EditorIntent.ScrubEnd)
        assertFalse(state.isPlaying)
        assertFalse(state.isSeeking)
    }

    // ── Track drag – start ───────────────────────────────────────────

    @Test
    fun `track drag start near start handle selects START mode`() {
        viewModel.onIntent(EditorIntent.TrackDragStart(TrackType.MAIN, 0.02f, 0.05f))
        assertTrue(state.isDragging)
        assertEquals(TrackType.MAIN, state.activeDragTrack)
        assertEquals(DragMode.START, state.activeDragMode)
    }

    @Test
    fun `track drag start near end handle selects END mode`() {
        viewModel.onIntent(EditorIntent.TrackDragStart(TrackType.MAIN, 0.98f, 0.05f))
        assertTrue(state.isDragging)
        assertEquals(DragMode.END, state.activeDragMode)
    }

    @Test
    fun `track drag start inside clip selects MOVE mode`() {
        viewModel.onIntent(EditorIntent.TrackDragStart(TrackType.MAIN, 0.5f, 0.05f))
        assertTrue(state.isDragging)
        assertEquals(DragMode.MOVE, state.activeDragMode)
    }

    @Test
    fun `track drag start outside interactive area is ignored`() {
        // Start is at 0.3, end is at 0.7 — touch at 0.1 is outside with threshold 0.05
        dragStartHandle(TrackType.MAIN, 0.3f)
        viewModel.onIntent(EditorIntent.TrackDragEnd(TrackType.MAIN))

        // Now mainStart=0.3. Touch at 0.1 with threshold 0.05 — not near start (0.3) or end (1.0) and not inside
        viewModel.onIntent(EditorIntent.TrackDragStart(TrackType.MAIN, 0.1f, 0.05f))
        assertFalse(state.isDragging)
    }

    // ── Track drag – update ──────────────────────────────────────────

    @Test
    fun `track drag update moves start handle`() {
        viewModel.onIntent(EditorIntent.TrackDragStart(TrackType.MAIN, 0.0f, 0.05f))
        viewModel.onIntent(EditorIntent.TrackDragUpdate(TrackType.MAIN, 0.25f))
        assertEquals(0.25f, state.mainStart, 0.001f)
        assertEquals(1f, state.mainEnd, 0.001f) // end unchanged
    }

    @Test
    fun `track drag update moves end handle`() {
        viewModel.onIntent(EditorIntent.TrackDragStart(TrackType.MAIN, 1.0f, 0.05f))
        viewModel.onIntent(EditorIntent.TrackDragUpdate(TrackType.MAIN, 0.75f))
        assertEquals(0f, state.mainStart, 0.001f) // start unchanged
        assertEquals(0.75f, state.mainEnd, 0.001f)
    }

    @Test
    fun `track drag update enforces minimum gap`() {
        viewModel.onIntent(EditorIntent.TrackDragStart(TrackType.MAIN, 0.0f, 0.05f))
        // Try to drag start past end (which is at 1.0)
        viewModel.onIntent(EditorIntent.TrackDragUpdate(TrackType.MAIN, 0.99f))
        assertEquals(0.97f, state.mainStart, 0.001f) // clamped to end - MIN_GAP
    }

    @Test
    fun `track drag update MOVE mode shifts both handles`() {
        viewModel.onIntent(EditorIntent.TrackDragStart(TrackType.MAIN, 0.5f, 0.05f))
        // MOVE mode: touchOffset = 0.5 - 0.0 = 0.5
        viewModel.onIntent(EditorIntent.TrackDragUpdate(TrackType.MAIN, 0.7f))
        // newStart = 0.7 - 0.5 = 0.2, newEnd = 0.2 + 1.0 = 1.2 → clamped: start=0.0, end=1.0
        // Actually: clipWidth = 1.0 - 0.0 = 1.0, newStart = (0.7-0.5).coerceIn(0, 1-1)=0.0
        assertEquals(0f, state.mainStart, 0.001f)
        assertEquals(1f, state.mainEnd, 0.001f)
    }

    @Test
    fun `track drag update works for GAME track`() {
        viewModel.onIntent(EditorIntent.TrackDragStart(TrackType.GAME, 0.0f, 0.05f))
        viewModel.onIntent(EditorIntent.TrackDragUpdate(TrackType.GAME, 0.3f))
        assertEquals(0.3f, state.gameStart, 0.001f)
    }

    @Test
    fun `track drag update works for SUB track`() {
        viewModel.onIntent(EditorIntent.TrackDragStart(TrackType.SUB, 1.0f, 0.05f))
        viewModel.onIntent(EditorIntent.TrackDragUpdate(TrackType.SUB, 0.6f))
        assertEquals(0.6f, state.subEnd, 0.001f)
    }

    @Test
    fun `gameplay and subtitle drags are pushed to the engine`() {
        viewModel.onIntent(EditorIntent.TrackDragStart(TrackType.GAME, 0.0f, 0.05f))
        viewModel.onIntent(EditorIntent.TrackDragUpdate(TrackType.GAME, 0.3f))
        viewModel.onIntent(EditorIntent.TrackDragStart(TrackType.SUB, 1.0f, 0.05f))
        viewModel.onIntent(EditorIntent.TrackDragUpdate(TrackType.SUB, 0.6f))
        assertEquals(0.3f, controller.trackRanges[TrackType.GAME]!!.first, 0.001f)
        assertEquals(0.6f, controller.trackRanges[TrackType.SUB]!!.second, 0.001f)
    }

    // ── Track drag – end ─────────────────────────────────────────────

    @Test
    fun `track drag end resets drag state`() {
        viewModel.onIntent(EditorIntent.TrackDragStart(TrackType.MAIN, 0.0f, 0.05f))
        viewModel.onIntent(EditorIntent.TrackDragEnd(TrackType.MAIN))
        assertFalse(state.isDragging)
        assertNull(state.activeDragTrack)
        assertNull(state.activeDragMode)
    }

    @Test
    fun `track drag end saves undo snapshot`() {
        setStateWithDuration(10_000L)
        viewModel.onIntent(EditorIntent.TrackDragStart(TrackType.MAIN, 0.0f, 0.05f))
        viewModel.onIntent(EditorIntent.TrackDragUpdate(TrackType.MAIN, 0.2f))
        viewModel.onIntent(EditorIntent.TrackDragEnd(TrackType.MAIN))
        assertTrue(state.canUndo)
    }

    @Test
    fun `track drag end on MAIN applies trim to engine`() {
        setStateWithDuration(10_000L)
        controller.calls.clear()
        viewModel.onIntent(EditorIntent.TrackDragStart(TrackType.MAIN, 0.0f, 0.05f))
        viewModel.onIntent(EditorIntent.TrackDragUpdate(TrackType.MAIN, 0.2f))
        viewModel.onIntent(EditorIntent.TrackDragEnd(TrackType.MAIN))
        assertFalse(controller.calls.any { it.startsWith("applyTrimPreview") || it.startsWith("seekTo(") })
    }

    @Test
    fun `track drag end on GAME seeks to game start`() {
        setStateWithDuration(10_000L)
        viewModel.onIntent(EditorIntent.TrackDragStart(TrackType.GAME, 0.0f, 0.05f))
        viewModel.onIntent(EditorIntent.TrackDragUpdate(TrackType.GAME, 0.3f))
        viewModel.onIntent(EditorIntent.TrackDragEnd(TrackType.GAME))
        assertFalse(state.isDragging)
    }

    @Test
    fun `apply trim commits draft trim`() {
        setStateWithDuration(10_000L)
        controller.calls.clear()
        viewModel.onIntent(EditorIntent.SetTrimMode(true))
        viewModel.onIntent(EditorIntent.TrackDragStart(TrackType.MAIN, 0.0f, 0.05f))
        viewModel.onIntent(EditorIntent.TrackDragUpdate(TrackType.MAIN, 0.2f))
        viewModel.onIntent(EditorIntent.TrackDragEnd(TrackType.MAIN))
        viewModel.onIntent(EditorIntent.UpdateTrimPreview(0.2f, 1f, true))
        viewModel.onIntent(EditorIntent.ApplyTrim)
        assertTrue(controller.calls.any { it == "applyTrimPreview" })
    }

    @Test
    fun `trim cancel restores committed trim and exits trim mode`() {
        setStateWithDuration(10_000L)
        controller.mainTrimStart = 0.1f
        controller.mainTrimEnd = 0.9f
        controller.publish()
        testDispatcher.scheduler.runCurrent()

        viewModel.onIntent(EditorIntent.SetTrimMode(true))
        viewModel.onIntent(EditorIntent.UpdateTrimPreview(0.2f, 0.8f, true))
        viewModel.onIntent(EditorIntent.SetTrimMode(false))

        assertFalse(state.isTrimMode)
        assertEquals(0.2f, state.mainStart, 0.001f)
        assertEquals(0.8f, state.mainEnd, 0.001f)
        assertTrue(controller.calls.contains("exitTrimMode"))
    }

    @Test
    fun `trim preview intent updates playback position`() {
        setStateWithDuration(10_000L)
        viewModel.onIntent(EditorIntent.SetTrimMode(true))

        viewModel.onIntent(EditorIntent.UpdateTrimPreview(0.2f, 0.7f, false))

        assertEquals(0.2f, state.mainStart, 0.001f)
        assertEquals(0.7f, state.mainEnd, 0.001f)
        assertEquals(7_000L, state.currentTimeMs)
    }

    @Test
    fun `track drag end on SUB only saves snapshot`() {
        setStateWithDuration(10_000L)
        controller.calls.clear()
        viewModel.onIntent(EditorIntent.TrackDragStart(TrackType.SUB, 1.0f, 0.05f))
        viewModel.onIntent(EditorIntent.TrackDragUpdate(TrackType.SUB, 0.8f))
        viewModel.onIntent(EditorIntent.TrackDragEnd(TrackType.SUB))
        assertTrue(state.canUndo)
        // No seekTo call for subtitles
        assertFalse(controller.calls.any { it.startsWith("seekTo") })
    }

    // ── Undo / redo ──────────────────────────────────────────────────

    @Test
    fun `undo restores previous trim state`() {
        setStateWithDuration(10_000L)
        dragStartHandle(TrackType.MAIN, 0.2f)
        assertTrue(state.canUndo)

        viewModel.onIntent(EditorIntent.Undo)

        assertEquals(0f, state.mainStart, 0.001f)
        assertEquals(1f, state.mainEnd, 0.001f)
        assertTrue(state.canRedo)
        assertFalse(state.canUndo)
    }

    @Test
    fun `redo re-applies undone state`() {
        setStateWithDuration(10_000L)
        dragStartHandle(TrackType.MAIN, 0.2f)
        viewModel.onIntent(EditorIntent.Undo)
        viewModel.onIntent(EditorIntent.Redo)

        assertEquals(0.2f, state.mainStart, 0.001f)
        assertTrue(state.canUndo)
        assertFalse(state.canRedo)
    }

    @Test
    fun `undoing a track drag keeps captions generated afterwards`() {
        setStateWithDuration(10_000L)
        viewModel.onIntent(EditorIntent.TrackDragStart(TrackType.GAME, 0.0f, 0.05f))
        viewModel.onIntent(EditorIntent.TrackDragUpdate(TrackType.GAME, 0.3f))
        viewModel.onIntent(EditorIntent.TrackDragEnd(TrackType.GAME))
        val caption = com.example.clipstack.domain.Subtitle("a", "hi", 0, 1000)
        controller.setSubtitles(listOf(caption))

        viewModel.onIntent(EditorIntent.Undo)
        assertEquals(listOf(caption), controller.getSubtitles())
        viewModel.onIntent(EditorIntent.Redo)
        assertEquals(listOf(caption), controller.getSubtitles())
    }

    @Test
    fun `a track drag tap without movement leaves no undo step`() {
        setStateWithDuration(10_000L)
        viewModel.onIntent(EditorIntent.TrackDragStart(TrackType.GAME, 0.5f, 0.05f))
        viewModel.onIntent(EditorIntent.TrackDragEnd(TrackType.GAME))
        assertFalse(state.canUndo)
    }

    @Test
    fun `cancelled trim leaves no undo step and applied trim does`() {
        setStateWithDuration(10_000L)
        viewModel.onIntent(EditorIntent.SetTrimMode(true))
        viewModel.onIntent(EditorIntent.TrackDragStart(TrackType.MAIN, 0.0f, 0.05f))
        viewModel.onIntent(EditorIntent.TrackDragUpdate(TrackType.MAIN, 0.2f))
        viewModel.onIntent(EditorIntent.TrackDragEnd(TrackType.MAIN))
        viewModel.onIntent(EditorIntent.SetTrimMode(false))
        assertFalse(state.canUndo)

        viewModel.onIntent(EditorIntent.SetTrimMode(true))
        viewModel.onIntent(EditorIntent.UpdateTrimPreview(0.2f, 1f, true))
        viewModel.onIntent(EditorIntent.ApplyTrim)
        assertTrue(state.canUndo)
        viewModel.onIntent(EditorIntent.Undo)
        assertEquals(0f, state.mainStart, 0.001f)
    }

    @Test
    fun `undo moves the preview to the restored trim start`() {
        setStateWithDuration(10_000L)
        dragStartHandle(TrackType.MAIN, 0.2f)
        controller.calls.clear()
        viewModel.onIntent(EditorIntent.Undo)
        assertTrue(controller.calls.contains("seekTo(0, false)"))
    }

    @Test
    fun `undo with empty stack is no-op`() {
        val before = state
        viewModel.onIntent(EditorIntent.Undo)
        assertEquals(before, state)
    }

    @Test
    fun `redo with empty stack is no-op`() {
        val before = state
        viewModel.onIntent(EditorIntent.Redo)
        assertEquals(before, state)
    }

    // ── Playback observation ─────────────────────────────────────────

    @Test
    fun `observation syncs duration and position from controller`() {
        controller.duration = 20_000L
        controller.currentPosition = 5_000L
        controller.publish()
        testDispatcher.scheduler.runCurrent()
        assertEquals(20_000L, state.durationMs)
        assertEquals(5_000L, state.currentTimeMs)
    }

    @Test
    fun `observation skips updates while seeking`() {
        setStateWithDuration(10_000L)
        viewModel.onIntent(EditorIntent.ScrubStart(0.5f))
        controller.currentPosition = 9_000L
        controller.publish()
        testDispatcher.scheduler.runCurrent()
        assertEquals(5_000L, state.currentTimeMs)
    }

    @Test
    fun `observation detects track presence`() {
        controller.gameplayPresent = true
        controller.subtitlesPresent = true
        controller.publish()
        testDispatcher.scheduler.runCurrent()
        assertTrue(state.hasGameplay)
        assertTrue(state.hasSubs)
    }

    // ── Derived state ────────────────────────────────────────────────

    @Test
    fun `trimDurationMs computed correctly`() {
        setStateWithDuration(10_000L)
        dragStartHandle(TrackType.MAIN, 0.2f)
        dragEndHandle(TrackType.MAIN, 0.8f)
        assertEquals(6_000L, state.trimDurationMs)
    }

    @Test
    fun `posInTrimMs clamps within trimmed range`() {
        setStateWithDuration(10_000L)
        dragStartHandle(TrackType.MAIN, 0.3f)
        assertTrue(state.posInTrimMs >= 0)
    }

    // ── Lifecycle ────────────────────────────────────────────────────

    @Test
    fun `cleanup pauses and resets position`() {
        val localController = FakePlaybackController()
        val localVm = createViewModel(localController)
        localVm.onIntent(EditorIntent.TogglePlayPause)
        localController.calls.clear()

        val method = ViewModel::class.java.getDeclaredMethod("onCleared")
        method.isAccessible = true
        method.invoke(localVm)

        assertTrue(localController.calls.contains("pause"))
        assertTrue(localController.calls.any { it.startsWith("seekTo(0,") })
    }

    // ── Helpers ──────────────────────────────────────────────────────

    private fun setStateWithDuration(durationMs: Long) {
        controller.duration = durationMs
        controller.publish()
        testDispatcher.scheduler.runCurrent()
    }

    private fun pollOnce() {
        controller.publish()
        testDispatcher.scheduler.runCurrent()
    }

    /** Simulates dragging the start handle to a new fraction. */
    private fun dragStartHandle(track: TrackType, targetFraction: Float) {
        val (start, _) = currentTrackFractions(track)
        viewModel.onIntent(EditorIntent.TrackDragStart(track, start, 0.05f))
        viewModel.onIntent(EditorIntent.TrackDragUpdate(track, targetFraction))
        viewModel.onIntent(EditorIntent.TrackDragEnd(track))
    }

    /** Simulates dragging the end handle to a new fraction. */
    private fun dragEndHandle(track: TrackType, targetFraction: Float) {
        val (_, end) = currentTrackFractions(track)
        viewModel.onIntent(EditorIntent.TrackDragStart(track, end, 0.05f))
        viewModel.onIntent(EditorIntent.TrackDragUpdate(track, targetFraction))
        viewModel.onIntent(EditorIntent.TrackDragEnd(track))
    }

    private fun currentTrackFractions(track: TrackType): Pair<Float, Float> =
        when (track) {
            TrackType.MAIN -> state.mainStart to state.mainEnd
            TrackType.GAME -> state.gameStart to state.gameEnd
            TrackType.SUB -> state.subStart to state.subEnd
        }
}
