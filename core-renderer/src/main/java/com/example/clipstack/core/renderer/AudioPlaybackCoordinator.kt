package com.example.clipstack.core.renderer

import android.media.MediaPlayer
import android.os.Build
import android.os.Handler

internal class AudioPlaybackCoordinator(
    private val handler: Handler,
) {
    private var audioStartRunnable: Runnable? = null

    fun startPlayback(
        player: MediaPlayer?,
        backgroundPlayer: MediaPlayer?,
        positionMs: Long,
        onStarted: () -> Unit,
    ) {
        audioStartRunnable?.let(handler::removeCallbacks)
        val mediaPlayer = player ?: return

        val doStart = {
            onStarted()
            mediaPlayer.start()
            backgroundPlayer?.let { bgPlayer ->
                bgPlayer.seekTo(positionMs.toInt())
                bgPlayer.start()
            }
        }

        mediaPlayer.setOnSeekCompleteListener { completedPlayer ->
            completedPlayer.setOnSeekCompleteListener(null)
            audioStartRunnable?.let(handler::removeCallbacks)
            doStart()
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            mediaPlayer.seekTo(positionMs, MediaPlayer.SEEK_CLOSEST)
        } else {
            mediaPlayer.seekTo(positionMs.toInt())
        }

        val fallback = Runnable { doStart() }
        audioStartRunnable = fallback
        handler.postDelayed(fallback, 300)
    }

    fun cancelPendingStart(player: MediaPlayer?) {
        audioStartRunnable?.let(handler::removeCallbacks)
        player?.setOnSeekCompleteListener(null)
    }

    fun pause(player: MediaPlayer?, backgroundPlayer: MediaPlayer?) {
        cancelPendingStart(player)
        if (player?.isPlaying == true) {
            player.pause()
        }
        if (backgroundPlayer?.isPlaying == true) {
            backgroundPlayer.pause()
        }
    }

    fun syncPlayback(
        player: MediaPlayer?,
        isPlaying: Boolean,
        expectedPositionMs: Long,
        onDriftDetected: (Long) -> Unit,
        onPausedRefresh: (Long) -> Unit,
    ) {
        val mediaPlayer = player ?: return
        if (isPlaying) {
            val audioPos = mediaPlayer.currentPosition.toLong()
            if (kotlin.math.abs(audioPos - expectedPositionMs) > 300L) {
                onDriftDetected(audioPos)
            }
        } else {
            onPausedRefresh(mediaPlayer.currentPosition.toLong())
        }
    }

    fun createBackgroundMusicPlayer(
        existingPlayer: MediaPlayer?,
        dataSourceSetup: MediaPlayer.() -> Unit,
        volume: Float,
        startImmediately: Boolean,
    ): MediaPlayer {
        existingPlayer?.release()
        return MediaPlayer().apply {
            dataSourceSetup()
            prepare()
            isLooping = true
            setVolume(volume, volume)
            if (startImmediately) start()
        }
    }
}
