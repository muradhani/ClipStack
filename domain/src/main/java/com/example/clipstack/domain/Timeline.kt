package com.example.clipstack.domain

/**
 * Represents the multi-track timeline of a project.
 */
data class Timeline(
    val mainVideo: VideoClip? = null,
    val gameplayVideo: VideoClip? = null,
    val layout: LayoutType = LayoutType.TOP_BOTTOM,
    val subtitles: List<Subtitle> = emptyList()
)
