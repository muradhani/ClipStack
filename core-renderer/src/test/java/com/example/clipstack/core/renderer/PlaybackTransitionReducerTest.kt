package com.example.clipstack.core.renderer

import com.example.clipstack.domain.editor.PreviewMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackTransitionReducerTest {

    private val reducer = PlaybackTransitionReducer()

    @Test
    fun `play enters playing mode and resets audio started`() {
        val current = PlaybackRuntimeState(
            engineState = PlaybackEngineState.PausedFrame(
                positionMs = 1_000L,
                previewRequestVersion = 2L,
                anchorToStart = true,
            ),
            previewMode = PreviewMode.PAUSED,
            requestedPositionMs = 1_000L,
            previewRequestVersion = 2L,
            isPlaying = false,
            audioStarted = true,
        )

        val next = reducer.reduce(current, PlaybackRuntimeEvent.Play(1_500L))

        assertTrue(next.engineState is PlaybackEngineState.Playing)
        assertEquals(PreviewMode.PLAYING, next.previewMode)
        assertTrue(next.isPlaying)
        assertFalse(next.audioStarted)
        assertEquals(1_500L, next.requestedPositionMs)
        assertEquals(3L, next.previewRequestVersion)
    }

    @Test
    fun `pause enters paused frame without changing requested position unexpectedly`() {
        val current = PlaybackRuntimeState(
            engineState = PlaybackEngineState.Playing(startPositionMs = 3_000L),
            previewMode = PreviewMode.PLAYING,
            requestedPositionMs = 3_000L,
            previewRequestVersion = 5L,
            isPlaying = true,
            audioStarted = true,
            trimLoopPlayback = true,
        )

        val next = reducer.reduce(current, PlaybackRuntimeEvent.Pause(3_250L))

        assertTrue(next.engineState is PlaybackEngineState.PausedFrame)
        assertEquals(PreviewMode.PAUSED, next.previewMode)
        assertFalse(next.isPlaying)
        assertFalse(next.audioStarted)
        assertFalse(next.trimLoopPlayback)
        assertEquals(3_250L, next.requestedPositionMs)
        assertEquals(6L, next.previewRequestVersion)
    }

    @Test
    fun `trim loop restart stays in playing mode and marks loop playback`() {
        val current = PlaybackRuntimeState(
            engineState = PlaybackEngineState.Playing(startPositionMs = 5_000L),
            previewMode = PreviewMode.PLAYING,
            requestedPositionMs = 5_000L,
            previewRequestVersion = 10L,
            isPlaying = true,
            audioStarted = true,
            trimModeActive = true,
        )

        val next = reducer.reduce(current, PlaybackRuntimeEvent.TrimLoopRestart(2_000L))

        assertTrue(next.engineState is PlaybackEngineState.Playing)
        assertEquals(PreviewMode.PLAYING, next.previewMode)
        assertEquals(2_000L, next.requestedPositionMs)
        assertTrue(next.trimLoopPlayback)
        assertFalse(next.audioStarted)
        assertEquals(11L, next.previewRequestVersion)
    }
}
