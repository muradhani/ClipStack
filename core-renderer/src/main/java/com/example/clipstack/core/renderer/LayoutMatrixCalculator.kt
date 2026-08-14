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

        val mainMatrix = FloatArray(16)
        val gameplayMatrix = FloatArray(16)
        Matrix.multiplyMM(mainMatrix, 0, compositionMatrix, 0, mainLayoutMatrix, 0)
        Matrix.multiplyMM(gameplayMatrix, 0, compositionMatrix, 0, gameplayLayoutMatrix, 0)

        return LayoutMatrices(
            mainMatrix = mainMatrix,
            gameplayMatrix = gameplayMatrix,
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
