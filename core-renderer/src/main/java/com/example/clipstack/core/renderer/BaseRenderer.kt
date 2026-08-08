package com.example.clipstack.core.renderer

import android.opengl.EGL14
import android.opengl.EGLSurface
import android.view.Surface
import com.example.clipstack.core.opengl.EglCore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Base implementation of a renderer that handles the EGL lifecycle on a coroutine-based background thread.
 * Pure coroutines - no Handler/HandlerThread.
 */
abstract class BaseRenderer : VideoEngine {

    // Coroutine-based GL thread using Default dispatcher (CPU-optimized)
    private val glRenderScope = CoroutineScope(Dispatchers.Default.limitedParallelism(1))
    private var glRenderJob: Job? = null
    
    // Mutex for thread-safe EGL operations
    private val eglMutex = Mutex()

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
                // Ignore detach if it's for an old surface that was already replaced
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
        runOnGLThread {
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
        runBlocking {
            runOnGLThreadSuspend {
                if (eglSurface != EGL14.EGL_NO_SURFACE) {
                    onDrawFrame()
                    if (timestampNs != -1L) {
                        eglCore?.setPresentationTime(eglSurface, timestampNs)
                    }
                    eglCore?.swapBuffers(eglSurface)
                }
            }
        }
    }

    override fun release() {
        runBlocking {
            runOnGLThreadSuspend {
                detachSurface()
                eglCore?.release()
                eglCore = null
            }
        }
        glRenderJob?.cancel()
    }

    /**
     * Posts an action on the GL rendering thread asynchronously.
     * Uses coroutines instead of Handler for non-blocking execution.
     */
    protected fun runOnGLThread(action: () -> Unit) {
        glRenderScope.launch {
            eglMutex.withLock {
                action()
            }
        }
    }

    /**
     * Posts a suspend action on the GL rendering thread asynchronously.
     * For use when you need to call suspend functions from non-suspend code.
     */
    protected fun runOnGLThreadAsync(action: suspend () -> Unit) {
        glRenderScope.launch {
            eglMutex.withLock {
                action()
            }
        }
    }

    /**
     * Posts an action on the GL rendering thread and suspends until complete.
     * For use in suspend functions.
     */
    protected suspend fun runOnGLThreadSuspend(action: () -> Unit) {
        eglMutex.withLock {
            action()
        }
    }

    /**
     * Called when the EGL surface is created.
     * GL context is current.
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
