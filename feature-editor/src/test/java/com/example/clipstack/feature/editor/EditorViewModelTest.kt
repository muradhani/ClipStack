package com.example.clipstack.feature.editor

import androidx.lifecycle.ViewModel
import com.example.clipstack.domain.editor.UndoRedoManager
import com.example.clipstack.domain.usecase.ScrubTimelineUseCase
import com.example.clipstack.domain.usecase.SeekPlaybackUseCase
import com.example.clipstack.domain.usecase.TogglePlayPauseUseCase
import com.example.clipstack.domain.usecase.UpdateTrimUseCase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
        // Cancel the ViewModel's viewModelScope to stop the polling coroutine
        viewModel.clearForTest()
        Dispatchers.resetMain()
    }

    private fun createViewModel(fake: FakePlaybackController = controller) = EditorViewModel(
        playbackController = fake,
        togglePlayPause = TogglePlayPauseUseCase(fake),
        seekPlayback = SeekPlaybackUseCase(fake),
        scrubTimeline = ScrubTimelineUseCase(fake),
        updateTrim = UpdateTrimUseCase(fake),
        undoRedoManager = UndoRedoManager(),
    )

    /** Calls the protected onCleared() via reflection to cancel viewModelScope. */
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

        assertTrue(state.isPlaying)
        assertTrue(controller.playing)
    }

    @Test
    fun `toggle play pause - pauses when playing`() {
        viewModel.onIntent(EditorIntent.TogglePlayPause) // play
        viewModel.onIntent(EditorIntent.TogglePlayPause) // pause

        assertFalse(state.isPlaying)
        assertFalse(controller.playing)
    }

    // ── Skip forward / back ──────────────────────────────────────────

    @Test
    fun `skip back seeks 5 seconds earlier`() {
        controller.currentPosition = 7_000L
        // Ensure state has matching values through polling
        setStateWithDuration(10_000L)

        viewModel.onIntent(EditorIntent.SkipBack)

        assertTrue(controller.calls.last().startsWith("seekTo(2000)"))
    }

    @Test
    fun `skip back clamps to zero`() {
        controller.currentPosition = 2_000L
        setStateWithDuration(10_000L)

        viewModel.onIntent(EditorIntent.SkipBack)

        assertTrue(controller.calls.last().startsWith("seekTo(0)"))
    }

    @Test
    fun `skip forward seeks 5 seconds later`() {
        controller.currentPosition = 3_000L
        setStateWithDuration(10_000L)

        viewModel.onIntent(EditorIntent.SkipForward)

        assertTrue(controller.calls.last().startsWith("seekTo(8000)"))
    }

    @Test
    fun `skip forward clamps to duration`() {
        controller.currentPosition = 8_000L
        setStateWithDuration(10_000L)

        viewModel.onIntent(EditorIntent.SkipForward)

        assertTrue(controller.calls.last().startsWith("seekTo(10000)"))
    }

    @Test
    fun `skip forward uses playFrom when already playing`() {
        setStateWithDuration(10_000L)
        viewModel.onIntent(EditorIntent.TogglePlayPause)
        controller.calls.clear()
        controller.currentPosition = 3_000L
        // Manually sync currentTimeMs for the skip calculation
        pollOnce()

        viewModel.onIntent(EditorIntent.SkipForward)

        assertTrue(controller.calls.any { it.startsWith("playFrom(8000)") })
    }

    // ── Scrubbing ────────────────────────────────────────────────────

    @Test
    fun `scrub start pauses playback and marks seeking`() {
        viewModel.onIntent(EditorIntent.TogglePlayPause) // playing
        assertTrue(state.isPlaying)

        viewModel.onIntent(EditorIntent.ScrubStart(0.5f))

        assertTrue(state.isSeeking)
        assertFalse(state.isPlaying)
        assertTrue(controller.calls.contains("pause"))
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
        viewModel.onIntent(EditorIntent.TogglePlayPause) // playing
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

    // ── Trim updates ─────────────────────────────────────────────────

    @Test
    fun `update main start changes state`() {
        viewModel.onIntent(EditorIntent.UpdateMainStart(0.2f))

        assertEquals(0.2f, state.mainStart, 0.001f)
    }

    @Test
    fun `main trim drag end applies trim and saves snapshot`() {
        setStateWithDuration(10_000L)

        viewModel.onIntent(EditorIntent.MainTrimDragEnd(0.1f, 0.9f))

        assertEquals(0.1f, controller.mainTrimStart, 0.001f)
        assertEquals(0.9f, controller.mainTrimEnd, 0.001f)
        assertTrue(state.canUndo)
    }

    @Test
    fun `game trim drag end saves snapshot and seeks`() {
        setStateWithDuration(10_000L)

        viewModel.onIntent(EditorIntent.GameTrimDragEnd(0.3f))

        assertTrue(state.canUndo)
        assertEquals(3_000L, state.currentTimeMs)
    }

    @Test
    fun `sub trim drag end saves snapshot only`() {
        viewModel.onIntent(EditorIntent.SubTrimDragEnd)

        assertTrue(state.canUndo)
    }

    // ── Undo / redo ──────────────────────────────────────────────────

    @Test
    fun `undo restores previous trim state`() {
        setStateWithDuration(10_000L)

        viewModel.onIntent(EditorIntent.MainTrimDragEnd(0.2f, 0.8f))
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

        viewModel.onIntent(EditorIntent.MainTrimDragEnd(0.2f, 0.8f))
        viewModel.onIntent(EditorIntent.Undo)
        viewModel.onIntent(EditorIntent.Redo)

        assertEquals(0.2f, state.mainStart, 0.001f)
        assertEquals(0.8f, state.mainEnd, 0.001f)
        assertTrue(state.canUndo)
        assertFalse(state.canRedo)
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

    // ── Playback polling ─────────────────────────────────────────────

    @Test
    fun `polling syncs duration and position from controller`() {
        controller.duration = 20_000L
        controller.currentPosition = 5_000L

        // Advance virtual time so the polling coroutine runs
        testDispatcher.scheduler.advanceTimeBy(50)
        testDispatcher.scheduler.runCurrent()

        assertEquals(20_000L, state.durationMs)
        assertEquals(5_000L, state.currentTimeMs)
    }

    @Test
    fun `polling skips updates while seeking`() {
        setStateWithDuration(10_000L)
        viewModel.onIntent(EditorIntent.ScrubStart(0.5f))
        controller.currentPosition = 9_000L

        testDispatcher.scheduler.advanceTimeBy(50)
        testDispatcher.scheduler.runCurrent()

        // Position should stay at scrub position, not controller's 9000
        assertEquals(5_000L, state.currentTimeMs)
    }

    @Test
    fun `polling detects track presence`() {
        controller.gameplayPresent = true
        controller.subtitlesPresent = true

        // Track info polls every 30 frames (~1s)
        testDispatcher.scheduler.advanceTimeBy(1_100)
        testDispatcher.scheduler.runCurrent()

        assertTrue(state.hasGameplay)
        assertTrue(state.hasSubs)
    }

    // ── Derived state ────────────────────────────────────────────────

    @Test
    fun `trimDurationMs computed correctly`() {
        setStateWithDuration(10_000L)
        viewModel.onIntent(EditorIntent.UpdateMainStart(0.2f))
        viewModel.onIntent(EditorIntent.UpdateMainEnd(0.8f))

        assertEquals(6_000L, state.trimDurationMs)
    }

    @Test
    fun `posInTrimMs clamps within trimmed range`() {
        setStateWithDuration(10_000L)
        viewModel.onIntent(EditorIntent.UpdateMainStart(0.3f))

        assertTrue(state.posInTrimMs >= 0)
    }

    // ── Lifecycle ────────────────────────────────────────────────────

    @Test
    fun `cleanup pauses and resets position`() {
        viewModel.onIntent(EditorIntent.TogglePlayPause)
        controller.calls.clear()

        // Trigger ViewModel cleanup by clearing its scope
        // We verify through the controller that pause + seekTo(0) were called
        // by creating a fresh ViewModel and letting it be garbage-collected
        val localController = FakePlaybackController()
        val localVm = createViewModel(localController)
        localVm.onIntent(EditorIntent.TogglePlayPause)
        localController.calls.clear()

        // Use reflection to call protected onCleared()
        val method = ViewModel::class.java.getDeclaredMethod("onCleared")
        method.isAccessible = true
        method.invoke(localVm)

        assertTrue(localController.calls.contains("pause"))
        assertTrue(localController.calls.contains("seekTo(0)"))
    }

    // ── Helpers ──────────────────────────────────────────────────────

    /**
     * Syncs the controller's duration (and position) into the ViewModel state
     * by advancing the test dispatcher so the polling coroutine runs.
     */
    private fun setStateWithDuration(durationMs: Long) {
        controller.duration = durationMs
        testDispatcher.scheduler.advanceTimeBy(50)
        testDispatcher.scheduler.runCurrent()
    }

    private fun pollOnce() {
        testDispatcher.scheduler.advanceTimeBy(50)
        testDispatcher.scheduler.runCurrent()
    }
}
