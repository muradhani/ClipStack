package com.example.clipstack.core.player

import com.example.clipstack.domain.editor.PlaybackController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackCoordinatorTest {

    private val controller = FakePlaybackController()
    private val coordinator = PlaybackCoordinator(controller)

    @Test
    fun `toggle play pause starts playback when paused`() {
        val result = coordinator.togglePlayPause(isCurrentlyPlaying = false)

        assertTrue(result)
        assertEquals(listOf("play"), controller.calls)
    }

    @Test
    fun `toggle play pause pauses when playing`() {
        val result = coordinator.togglePlayPause(isCurrentlyPlaying = true)

        assertFalse(result)
        assertEquals(listOf("pause"), controller.calls)
    }

    @Test
    fun `skip back seeks when paused`() {
        coordinator.skipBack(currentTimeMs = 7_000L, isPlaying = false)

        assertEquals(listOf("seekTo(2000)"), controller.calls)
    }

    @Test
    fun `skip forward resumes from new position when playing`() {
        coordinator.skipForward(currentTimeMs = 3_000L, durationMs = 10_000L, isPlaying = true)

        assertEquals(listOf("playFrom(8000)"), controller.calls)
    }

    @Test
    fun `stop and reset pauses then seeks to zero`() {
        coordinator.stopAndReset()

        assertEquals(listOf("pause", "seekTo(0)"), controller.calls)
    }

    private class FakePlaybackController : PlaybackController {
        val calls = mutableListOf<String>()

        override fun play() {
            calls += "play"
        }

        override fun playFrom(positionMs: Long) {
            calls += "playFrom($positionMs)"
        }

        override fun pause() {
            calls += "pause"
        }

        override fun seekTo(positionMs: Long) {
            calls += "seekTo($positionMs)"
        }

        override fun isPlaying(): Boolean = false
        override fun getCurrentPositionMs(): Long = 0L
        override fun getDurationMs(): Long = 0L
        override fun setMainTrimFraction(start: Float, end: Float) = Unit
        override fun hasGameplayVideo(): Boolean = false
        override fun hasSubtitles(): Boolean = false
    }
}
