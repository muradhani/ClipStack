package com.example.clipstack.domain

import android.net.Uri

/**
 * Represents a video file from the device storage.
 */
data class MediaItem(
    val uri: Uri,
    val name: String,
    val durationMs: Long,
    val size: Long,
    val width: Int,
    val height: Int,
    val dateAdded: Long
)
