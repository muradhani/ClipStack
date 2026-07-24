package com.example.clipstack.domain

import android.net.Uri

/**
 * Represents a video clip in the timeline.
 */
data class VideoClip(
    val id: String,
    val uri: Uri,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val rotation: Int = 0,
    val startTimeMs: Long = 0,
    val endTimeMs: Long = durationMs
)
