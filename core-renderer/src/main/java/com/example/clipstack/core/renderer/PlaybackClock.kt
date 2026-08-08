package com.example.clipstack.core.renderer

internal class PlaybackClock(
    private val nanoTimeProvider: () -> Long = System::nanoTime,
) {
    @Volatile private var positionMs = 0L
    @Volatile private var playbackOriginMs = 0L
    @Volatile private var playbackOriginNano = 0L

    fun reset(positionMs: Long = 0L) {
        this.positionMs = positionMs
        playbackOriginMs = positionMs
        playbackOriginNano = 0L
    }

    fun seekTo(positionMs: Long, isPlaying: Boolean) {
        this.positionMs = positionMs
        if (isPlaying) {
            anchor(positionMs)
        }
    }

    fun anchor(positionMs: Long) {
        this.positionMs = positionMs
        playbackOriginMs = positionMs
        playbackOriginNano = nanoTimeProvider()
    }

    fun pause(durationMs: Long): Long {
        positionMs = currentPositionMs(durationMs, isPlaying = true).coerceAtMost(durationMs)
        playbackOriginNano = 0L
        return positionMs
    }

    fun currentPositionMs(durationMs: Long, isPlaying: Boolean): Long {
        val position = if (isPlaying && playbackOriginNano > 0L) {
            val elapsed = (nanoTimeProvider() - playbackOriginNano) / 1_000_000L
            playbackOriginMs + elapsed
        } else {
            positionMs
        }
        return if (durationMs > 0L) position.coerceIn(0L, durationMs) else position
    }

    fun storedPositionMs(): Long = positionMs

    fun isAnchored(): Boolean = playbackOriginNano > 0L
}
