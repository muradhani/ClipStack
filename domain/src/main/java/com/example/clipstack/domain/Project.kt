package com.example.clipstack.domain

/**
 * Metadata for a ClipStack project.
 */
data class Project(
    val id: String,
    val name: String,
    val width: Int = 1080,
    val height: Int = 1920,
    val fps: Int = 60,
    val timeline: Timeline = Timeline()
)
