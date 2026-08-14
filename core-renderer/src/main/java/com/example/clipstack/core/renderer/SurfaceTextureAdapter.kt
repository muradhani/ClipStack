package com.example.clipstack.core.renderer

import android.graphics.SurfaceTexture

internal interface SurfaceTextureAdapter {
    val timestamp: Long
    fun updateTexImage()
    fun getTransformMatrix(transformMatrix: FloatArray)
}

internal class AndroidSurfaceTextureAdapter(
    private val surfaceTexture: SurfaceTexture,
) : SurfaceTextureAdapter {
    override val timestamp: Long
        get() = surfaceTexture.timestamp

    override fun updateTexImage() {
        surfaceTexture.updateTexImage()
    }

    override fun getTransformMatrix(transformMatrix: FloatArray) {
        surfaceTexture.getTransformMatrix(transformMatrix)
    }
}
