package com.example.clipstack.core.renderer

/**
 * What the GL thread should render on the next frame.
 * Read-only snapshot consumed by onDrawFrame().
 */
internal sealed interface RenderIntent {
    data object PlayForward : RenderIntent
    data class ShowFrame(val positionUs: Long) : RenderIntent
    data class ShowPreview(
        val positionUs: Long,
        val requestVersion: Long,
        val anchorToStart: Boolean,
    ) : RenderIntent
}
