package com.example.clipstack.domain

/**
 * A background / gameplay clip offered by the in-app library.
 *
 * Entries come from a JSON catalog (remote first, bundled asset as fallback),
 * so new clips can be published without shipping a new APK.
 */
data class GameplayClip(
    val id: String,
    val title: String,
    val category: String,
    val videoUrl: String,
    val thumbnailUrl: String? = null,
    val durationMs: Long = 0L,
    val width: Int = 0,
    val height: Int = 0,
    val sizeBytes: Long = 0L,
    val credit: String? = null,
    val license: String? = null
) {
    /** Stable on-disk name derived from the id, so a clip is only downloaded once. */
    val fileName: String
        get() = "${id.replace(Regex("[^A-Za-z0-9_-]"), "_")}.mp4"
    
    /** Duration in seconds. */
    val duration: Int
        get() = (durationMs / 1000).toInt()
}
