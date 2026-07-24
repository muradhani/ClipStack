package com.example.clipstack.core.renderer

import android.opengl.GLES11Ext
import android.opengl.GLES30
import com.example.clipstack.core.opengl.Shader
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * Renderer for External OES textures (from MediaCodec).
 * Supports drawing to a specific rectangle on the screen using normalized coordinates.
 */
class OesRenderer {

    private val vertexSource = """
        #version 300 es
        layout(location = 0) in vec4 aPosition;
        layout(location = 1) in vec2 aTexCoord;
        uniform mat4 uSTMatrix;
        uniform mat4 uModelMatrix;
        out vec2 vTexCoord;
        void main() {
            gl_Position = uModelMatrix * aPosition;
            vTexCoord = (uSTMatrix * vec4(aTexCoord, 0.0, 1.0)).xy;
        }
    """.trimIndent()

    private val fragmentSource = """
        #version 300 es
        #extension GL_OES_EGL_image_external_essl3 : require
        precision mediump float;
        in vec2 vTexCoord;
        uniform samplerExternalOES sTexture;
        out vec4 fragColor;
        void main() {
            fragColor = texture(sTexture, vTexCoord);
        }
    """.trimIndent()

    private lateinit var shader: Shader
    private lateinit var vertexBuffer: FloatBuffer
    private lateinit var textureBuffer: FloatBuffer

    private val vertices = floatArrayOf(
        -1.0f, -1.0f, 0.0f,
         1.0f, -1.0f, 0.0f,
        -1.0f,  1.0f, 0.0f,
         1.0f,  1.0f, 0.0f
    )

    private val texCoords = floatArrayOf(
        0.0f, 0.0f,
        1.0f, 0.0f,
        0.0f, 1.0f,
        1.0f, 1.0f
    )

    fun setup() {
        shader = Shader(vertexSource, fragmentSource)
        
        vertexBuffer = ByteBuffer.allocateDirect(vertices.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .put(vertices)
        vertexBuffer.position(0)

        textureBuffer = ByteBuffer.allocateDirect(texCoords.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .put(texCoords)
        textureBuffer.position(0)
    }

    /**
     * Draws the texture.
     * @param textureId The OES texture ID.
     * @param stMatrix SurfaceTexture transform matrix.
     * @param modelMatrix 4x4 matrix for positioning/scaling.
     */
    fun draw(textureId: Int, stMatrix: FloatArray, modelMatrix: FloatArray) {
        shader.use()

        val uSTMatrix = shader.getUniformLocation("uSTMatrix")
        GLES30.glUniformMatrix4fv(uSTMatrix, 1, false, stMatrix, 0)

        val uModelMatrix = shader.getUniformLocation("uModelMatrix")
        GLES30.glUniformMatrix4fv(uModelMatrix, 1, false, modelMatrix, 0)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId)

        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 12, vertexBuffer)

        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, 8, textureBuffer)

        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)

        GLES30.glDisableVertexAttribArray(0)
        GLES30.glDisableVertexAttribArray(1)
    }

    fun release() {
        if (::shader.isInitialized) {
            shader.release()
        }
    }
}
