package com.example.clipstack.core.renderer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackEngineStateTest {

    @Test
    fun `paused frame state keeps exact request data`() {
        val state = PlaybackEngineState.PausedFrame(
            positionMs = 1_250L,
            previewRequestVersion = 7L,
            anchorToStart = false,
        )

        assertEquals(1_250L, state.positionMs)
        assertEquals(7L, state.previewRequestVersion)
        assertTrue(!state.anchorToStart)
    }

    @Test
    fun `scrubbing state keeps target and anchor`() {
        val state = PlaybackEngineState.Scrubbing(
            targetPositionMs = 8_000L,
            previewRequestVersion = 11L,
            anchorToStart = true,
        )

        assertEquals(8_000L, state.targetPositionMs)
        assertEquals(11L, state.previewRequestVersion)
        assertTrue(state.anchorToStart)
    }

    @Test
    fun `playing state keeps playback start position`() {
        val state = PlaybackEngineState.Playing(startPositionMs = 3_333L)

        assertEquals(3_333L, state.startPositionMs)
    }
}
