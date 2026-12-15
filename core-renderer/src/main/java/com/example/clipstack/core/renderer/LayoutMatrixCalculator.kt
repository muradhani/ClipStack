package com.example.clipstack.core.renderer

import android.opengl.Matrix
import com.example.clipstack.domain.LayoutType

internal data class LayoutMatrixSpec(
    val width: Int,
    val height: Int,
    val aspectRatioWidth: Float,
    val aspectRatioHeight: Float,
    val layoutType: LayoutType,
    val mainVideoWidth: Int?,
    val mainVideoHeight: Int?,
    val gameplayVideoWidth: Int?,
    val gameplayVideoHeight: Int?,
)

internal data class LayoutMatrices(
    val mainMatrix: FloatArray,
    val gameplayMatrix: FloatArray,
    /** Visible share (x, y) of each frame; below 1 the frame is centre-cropped. */
    val mainTexScale: FloatArray = floatArrayOf(1f, 1f),
    val gameplayTexScale: FloatArray = floatArrayOf(1f, 1f),
)

internal class LayoutMatrixCalculator {
    fun calculate(spec: LayoutMatrixSpec): LayoutMatrices {
        if (spec.width <= 0 || spec.height <= 0) {
            return LayoutMatrices(
                mainMatrix = identityMatrix(),
                gameplayMatrix = identityMatrix(),
            )
        }

        val compositionMatrix = identityMatrix()
        val viewAspect = spec.width.toFloat() / spec.height
        val projectAspect = spec.aspectRatioWidth / spec.aspectRatioHeight

        if (projectAspect > viewAspect) {
            Matrix.scaleM(compositionMatrix, 0, 1f, viewAspect / projectAspect, 1f)
        } else if (projectAspect < viewAspect) {
            Matrix.scaleM(compositionMatrix, 0, projectAspect / viewAspect, 1f, 1f)
        }

        val mainLayoutMatrix = identityMatrix()
        val gameplayLayoutMatrix = identityMatrix()

        when (spec.layoutType) {
            LayoutType.FULL_SCREEN -> Unit
            LayoutType.TOP_BOTTOM -> {
                Matrix.translateM(mainLayoutMatrix, 0, 0f, 0.5f, 0f)
                Matrix.scaleM(mainLayoutMatrix, 0, 1f, 0.5f, 1f)
                Matrix.translateM(gameplayLayoutMatrix, 0, 0f, -0.5f, 0f)
                Matrix.scaleM(gameplayLayoutMatrix, 0, 1f, 0.5f, 1f)
            }
            LayoutType.LEFT_RIGHT -> {
                Matrix.translateM(mainLayoutMatrix, 0, -0.5f, 0f, 0f)
                Matrix.scaleM(mainLayoutMatrix, 0, 0.5f, 1f, 1f)
                Matrix.translateM(gameplayLayoutMatrix, 0, 0.5f, 0f, 0f)
                Matrix.scaleM(gameplayLayoutMatrix, 0, 0.5f, 1f, 1f)
            }
            LayoutType.PICTURE_IN_PICTURE -> {
                Matrix.translateM(gameplayLayoutMatrix, 0, 0.6f, -0.6f, 0f)
                Matrix.scaleM(gameplayLayoutMatrix, 0, 0.3f, 0.3f, 1f)
            }
        }

        val mainRegionAspect = when (spec.layoutType) {
            LayoutType.TOP_BOTTOM -> projectAspect * 2f
            LayoutType.LEFT_RIGHT -> projectAspect / 2f
            else -> projectAspect
        }
        val gameplayRegionAspect = when (spec.layoutType) {
            LayoutType.TOP_BOTTOM -> projectAspect * 2f
            LayoutType.LEFT_RIGHT -> projectAspect / 2f
            LayoutType.PICTURE_IN_PICTURE -> projectAspect
            else -> projectAspect
        }

        // Split layouts fill each half edge to edge, cropping the overflow; the other
        // layouts keep the whole frame visible and letterbox it.
        val fillRegions = fillsRegions(spec.layoutType)
        var mainTexScale = floatArrayOf(1f, 1f)
        var gameplayTexScale = floatArrayOf(1f, 1f)
        if (fillRegions) {
            mainTexScale = coverCropScale(spec.mainVideoWidth, spec.mainVideoHeight, mainRegionAspect)
            gameplayTexScale = coverCropScale(
                spec.gameplayVideoWidth, spec.gameplayVideoHeight, gameplayRegionAspect,
            )
        } else {
            applyAspectFit(
                matrix = mainLayoutMatrix,
                videoWidth = spec.mainVideoWidth,
                videoHeight = spec.mainVideoHeight,
                regionAspect = mainRegionAspect,
            )
            applyAspectFit(
                matrix = gameplayLayoutMatrix,
                videoWidth = spec.gameplayVideoWidth,
                videoHeight = spec.gameplayVideoHeight,
                regionAspect = gameplayRegionAspect,
            )
        }

        val mainMatrix = FloatArray(16)
        val gameplayMatrix = FloatArray(16)
        Matrix.multiplyMM(mainMatrix, 0, compositionMatrix, 0, mainLayoutMatrix, 0)
        Matrix.multiplyMM(gameplayMatrix, 0, compositionMatrix, 0, gameplayLayoutMatrix, 0)

        return LayoutMatrices(
            mainMatrix = mainMatrix,
            gameplayMatrix = gameplayMatrix,
            mainTexScale = mainTexScale,
            gameplayTexScale = gameplayTexScale,
        )
    }

    private fun applyAspectFit(
        matrix: FloatArray,
        videoWidth: Int?,
        videoHeight: Int?,
        regionAspect: Float,
    ) {
        if (videoWidth == null || videoHeight == null || videoWidth <= 0 || videoHeight <= 0) return
        val videoAspect = videoWidth.toFloat() / videoHeight
        if (videoAspect > regionAspect) {
            Matrix.scaleM(matrix, 0, 1f, regionAspect / videoAspect, 1f)
        } else if (videoAspect < regionAspect) {
            Matrix.scaleM(matrix, 0, videoAspect / regionAspect, 1f, 1f)
        }
    }

    private fun identityMatrix(): FloatArray = FloatArray(16).apply { Matrix.setIdentityM(this, 0) }
}

/** Layouts whose two videos each fill their half of the canvas (cropped, not letterboxed). */
internal fun fillsRegions(layout: LayoutType): Boolean =
    layout == LayoutType.TOP_BOTTOM || layout == LayoutType.LEFT_RIGHT

private val AspectPresets = listOf(
    9f to 16f, 16f to 9f, 1f to 1f, 4f to 5f, 21f to 9f, 4f to 3f,
)

/** The editor's preset aspect ratio closest to [aspect] (width / height), compared by ratio. */
internal fun nearestAspectPreset(aspect: Float): Pair<Float, Float> =
    AspectPresets.minByOrNull { (w, h) -> kotlin.math.abs(kotlin.math.ln(aspect / (w / h))) }!!

/**
 * Visible share (x, y) of a [videoWidth] x [videoHeight] frame so that it covers a region of
 * [regionAspect] (width / height) without distortion; the overflow is cropped evenly.
 */
internal fun coverCropScale(videoWidth: Int?, videoHeight: Int?, regionAspect: Float): FloatArray {
    if (videoWidth == null || videoHeight == null || videoWidth <= 0 || videoHeight <= 0) {
        return floatArrayOf(1f, 1f)
    }
    val videoAspect = videoWidth.toFloat() / videoHeight
    return when {
        videoAspect > regionAspect -> floatArrayOf(regionAspect / videoAspect, 1f)
        videoAspect < regionAspect -> floatArrayOf(1f, videoAspect / regionAspect)
        else -> floatArrayOf(1f, 1f)
    }
}
