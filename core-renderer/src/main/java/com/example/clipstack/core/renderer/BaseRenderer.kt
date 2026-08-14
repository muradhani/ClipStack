package com.example.clipstack.core.renderer

import android.opengl.EGL14
import android.opengl.EGLSurface
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import com.example.clipstack.core.opengl.EglCore
import java.util.concurrent.CountDownLatch

/**
 * Base implementation of a renderer that handles the EGL lifecycle on a dedicated GL HandlerThread.
 * Uses a real dedicated thread for consistent frame timing with zero dispatch latency.
 */
abstract class BaseRenderer : VideoEngine {

    // Dedicated GL thread — guaranteed timing, no shared pool contention
    private val glThread = HandlerThread("GLRenderThread").apply { start() }
    private val glHandler = Handler(glThread.looper)

    // Guard to prevent render requests from piling up when GL thread is slow
    @Volatile private var renderPending = false

    protected var eglCore: EglCore? = null
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var attachedSurface: Surface? = null
    private var surfaceReady = false

    @Volatile
    protected var width: Int = 0
    @Volatile
    protected var height: Int = 0

    @Volatile
    protected var aspectRatio = 9f to 16f

    override fun getOutputAspectRatio(): Pair<Float, Float> = aspectRatio

    override fun setOutputAspectRatio(width: Float, height: Float) {
        aspectRatio = width to height
    }

    override fun attachSurface(surface: Surface, width: Int, height: Int) {
        this.width = width
        this.height = height
        runOnGLThread {
            if (attachedSurface == surface) return@runOnGLThread

            // Release existing surface first if re-attaching
            if (eglSurface != EGL14.EGL_NO_SURFACE) {
                eglCore?.releaseSurface(eglSurface)
                eglSurface = EGL14.EGL_NO_SURFACE
            }
            attachedSurface = surface

            if (eglCore == null) {
                eglCore = EglCore()
            }
            if (!surface.isValid) return@runOnGLThread
            try {
                eglSurface = eglCore!!.createWindowSurface(surface)
                eglCore!!.makeCurrent(eglSurface)
                if (!surfaceReady) {
                    onSurfaceCreated()
                    surfaceReady = true
                }
                onSurfaceChanged(width, height)
            } catch (e: RuntimeException) {
                android.util.Log.w("BaseRenderer", "Failed to create window surface", e)
                eglSurface = EGL14.EGL_NO_SURFACE
            }
        }
    }

    override fun detachSurface(surface: Surface?) {
        runOnGLThread {
            if (surface != null && attachedSurface != surface) {
                return@runOnGLThread
            }

            onSurfaceDestroyed()
            surfaceReady = false
            attachedSurface = null
            eglCore?.let {
                if (eglSurface != EGL14.EGL_NO_SURFACE) {
                    it.releaseSurface(eglSurface)
                    eglSurface = EGL14.EGL_NO_SURFACE
                }
            }
        }
    }

    override fun renderFrame() {
        renderFrame(-1L)
    }

    override fun renderFrame(timestampNs: Long) {
        // Skip if a render is already queued — prevents pile-up
        if (renderPending) return
        renderPending = true
        glHandler.post {
            renderPending = false
            if (eglSurface != EGL14.EGL_NO_SURFACE) {
                onDrawFrame()
                if (timestampNs != -1L) {
                    eglCore?.setPresentationTime(eglSurface, timestampNs)
                }
                eglCore?.swapBuffers(eglSurface)
            }
        }
    }

    /**
     * Renders a single frame synchronously, blocking until the GL thread completes.
     * Used for offline export where each frame must finish before the encoder drains.
     */
    fun renderFrameBlocking(timestampNs: Long) {
        val latch = CountDownLatch(1)
        glHandler.post {
            if (eglSurface != EGL14.EGL_NO_SURFACE) {
                onDrawFrame()
                if (timestampNs != -1L) {
                    eglCore?.setPresentationTime(eglSurface, timestampNs)
                }
                eglCore?.swapBuffers(eglSurface)
            }
            latch.countDown()
        }
        latch.await()
    }

    override fun release() {
        val latch = CountDownLatch(1)
        glHandler.post {
            detachSurface()
            eglCore?.release()
            eglCore = null
            latch.countDown()
        }
        latch.await()
        glThread.quitSafely()
    }

    /**
     * Posts an action on the dedicated GL thread asynchronously.
     */
    protected fun runOnGLThread(action: () -> Unit) {
        glHandler.post(action)
    }

    /**
     * Posts a suspend action on the GL thread asynchronously.
     * Provided for API compatibility — executes the action synchronously on the GL thread.
     */
    protected fun runOnGLThreadAsync(action: suspend () -> Unit) {
        glHandler.post {
            kotlinx.coroutines.runBlocking { action() }
        }
    }

    /**
     * Runs an action on the GL thread and blocks until complete.
     */
    protected suspend fun runOnGLThreadSuspend(action: () -> Unit) {
        val latch = CountDownLatch(1)
        glHandler.post {
            action()
            latch.countDown()
        }
        latch.await()
    }

    /**
     * Called when the EGL surface is created. GL context is current.
     */
    abstract fun onSurfaceCreated()

    /**
     * Called when the surface dimensions change.
     */
    abstract fun onSurfaceChanged(width: Int, height: Int)

    /**
     * Called to draw a frame.
     */
    abstract fun onDrawFrame()

    /**
     * Called when the surface is being destroyed.
     */
    abstract fun onSurfaceDestroyed()
}
