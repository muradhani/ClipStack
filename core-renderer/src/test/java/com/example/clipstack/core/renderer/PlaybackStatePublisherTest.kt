package com.example.clipstack.core.renderer

import com.example.clipstack.domain.editor.PreviewMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackStatePublisherTest {

    @Test
    fun `diagnostics reflects detached surface and preview frame state`() {
        val runtimeState = PlaybackRuntimeState(
            engineState = PlaybackEngineState.SurfaceDetached(
                lastKnownPositionMs = 4_000L,
                previewRequestVersion = 3L,
                anchorToStart = false,
            ),
            previewMode = PreviewMode.PAUSED,
            requestedPositionMs = 4_000L,
            previewRequestVersion = 3L,
            isPlaying = false,
            audioStarted = false,
        )
        val previewFrameState = PreviewFrameState(
            lastResolvedFrameUs = 7_000_000L,
            lastPresentedTimestampNs = 123_456_789L,
        )

        val diagnostics = PlaybackStatePublisher.diagnostics(runtimeState, previewFrameState)

        assertEquals("SurfaceDetached", diagnostics.engineState)
        assertEquals(4_000L, diagnostics.requestedPositionMs)
        assertEquals(3L, diagnostics.previewRequestVersion)
        assertEquals(7_000_000L, diagnostics.lastResolvedFrameUs)
        assertEquals(123_456_789L, diagnostics.lastPresentedTimestampNs)
        assertFalse(diagnostics.surfaceAttached)
    }

    @Test
    fun `playback reflects trim snapshot and runtime flags`() {
        val runtimeState = PlaybackRuntimeState(
            engineState = PlaybackEngineState.Playing(startPositionMs = 2_000L),
            previewMode = PreviewMode.PLAYING,
            requestedPositionMs = 2_000L,
            previewRequestVersion = 9L,
            isPlaying = true,
            audioStarted = true,
            trimLoopPlayback = true,
        )
        val trimSnapshot = TrimStateSnapshot(
            committedStartFrac = 0.1f,
            committedEndFrac = 0.9f,
            draftStartFrac = 0.2f,
            draftEndFrac = 0.8f,
            isInTrimMode = true,
            activeHandle = TrimHandle.END,
        )

        val playback = PlaybackStatePublisher.playback(
            runtimeState = runtimeState,
            trimSnapshot = trimSnapshot,
            currentPositionMs = 2_250L,
            durationMs = 10_000L,
            hasGameplay = true,
            hasSubtitles = true,
            aspectRatio = 16f / 9f,
        )

        assertTrue(playback.isPlaying)
        assertEquals(2_250L, playback.currentTimeMs)
        assertEquals(10_000L, playback.durationMs)
        assertEquals(0.2f, playback.mainTrimStart, 0.001f)
        assertEquals(0.8f, playback.mainTrimEnd, 0.001f)
        assertEquals("END", playback.trimActiveHandle)
        assertTrue(playback.isTrimLooping)
        assertTrue(playback.hasGameplay)
        assertTrue(playback.hasSubtitles)
    }
}
