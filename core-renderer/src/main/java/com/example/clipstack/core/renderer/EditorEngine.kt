package com.example.clipstack.core.renderer

import android.net.Uri
import com.example.clipstack.domain.LayoutType
import com.example.clipstack.domain.editor.PlaybackObserver
import com.example.clipstack.domain.Timeline

interface EditorEngine : VideoEngine, PlaybackObserver {
    fun addGameplayVideo(uri: Uri)
    fun setLayout(layout: LayoutType)
    fun setOutputAspectRatio(widthRatio: Float, heightRatio: Float)
    fun getOutputAspectRatio(): Pair<Float, Float>
    fun addSubtitle(text: String, color: Int = android.graphics.Color.WHITE, positionY: Float = 0.75f)
    fun getTimeline(): Timeline
    fun getMainVideoUri(): Uri?
    fun getTrimRange(): Pair<Float, Float>
    fun setBackgroundMusic(uri: Uri)
    fun removeBackgroundMusic()
    fun setBackgroundMusicVolume(volume: Float)
    fun getBackgroundMusicVolume(): Float
    fun getBackgroundMusicUri(): Uri?
    fun hasBackgroundMusic(): Boolean
    fun renderFrameBlocking(timestampNs: Long)
}
