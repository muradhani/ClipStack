package com.example.clipstack.core.renderer

import android.net.Uri
import com.example.clipstack.domain.LayoutType
import com.example.clipstack.domain.Subtitle
import com.example.clipstack.domain.Timeline

interface EditorEngine : VideoEngine {
    fun addGameplayVideo(uri: Uri)
    fun setLayout(layout: LayoutType)

    /** Exchanges the main and gameplay clips; no-op without a gameplay clip. */
    fun swapVideos()
    fun addSubtitle(subtitle: Subtitle)
    fun addSubtitle(
        text: String,
        startTimeMs: Long = 0,
        endTimeMs: Long = 100000,
        color: Int = android.graphics.Color.WHITE,
        fontSize: Float = 48f,
        positionX: Float = 0.5f,
        positionY: Float = 0.75f,
    )
    fun clearSubtitles()
    fun setBackgroundMusic(uri: Uri)
    fun removeBackgroundMusic()
    fun setBackgroundMusicVolume(volume: Float)
    fun getBackgroundMusicVolume(): Float
    fun getBackgroundMusicUri(): Uri?
    fun hasBackgroundMusic(): Boolean
    fun getTimeline(): Timeline
    fun getMainVideoUri(): Uri?
    fun setProStatus(isPro: Boolean)
}
