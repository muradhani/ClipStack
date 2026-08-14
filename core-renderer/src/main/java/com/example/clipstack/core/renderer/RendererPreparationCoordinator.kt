package com.example.clipstack.core.renderer

import android.content.Context
import com.example.clipstack.domain.Timeline

internal data class PreparedRenderers(
    val mainRenderer: ClipRenderer?,
    val gameplayRenderer: ClipRenderer?,
)

internal class RendererPreparationCoordinator(
    private val context: Context,
) {
    fun prepare(
        timeline: Timeline,
        currentMainRenderer: ClipRenderer?,
        currentGameplayRenderer: ClipRenderer?,
    ): PreparedRenderers {
        val preparedMainRenderer = prepareRenderer(
            currentRenderer = currentMainRenderer,
            clip = timeline.mainVideo,
            isMaster = true
        )
        val preparedGameplayRenderer = prepareRenderer(
            currentRenderer = currentGameplayRenderer,
            clip = timeline.gameplayVideo,
            isMaster = false
        )
        return PreparedRenderers(
            mainRenderer = preparedMainRenderer,
            gameplayRenderer = preparedGameplayRenderer,
        )
    }

    private fun prepareRenderer(
        currentRenderer: ClipRenderer?,
        clip: com.example.clipstack.domain.VideoClip?,
        isMaster: Boolean
    ): ClipRenderer? {
        if (clip == null) {
            currentRenderer?.cleanup()
            return null
        }
        if (currentRenderer != null && currentRenderer.clip.id == clip.id) {
            return currentRenderer
        }
        currentRenderer?.cleanup()
        return ClipRenderer(context, clip).apply { prepare(isMaster) }
    }
}
