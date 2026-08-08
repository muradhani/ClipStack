package com.example.clipstack.common.ui

import android.graphics.PixelFormat
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.example.clipstack.core.renderer.VideoEngine
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/**
 * A Compose wrapper for an OpenGL SurfaceView.
 */
@Composable
fun GLView(
    engine: VideoEngine,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val surfaceView = remember {
        SurfaceView(context).apply {
            // Force 32-bit RGBA for accurate color reproduction
            holder.setFormat(PixelFormat.RGBA_8888)
        }
    }

    DisposableEffect(engine) {
        val callback = object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {
                // Handled in surfaceChanged
            }

            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                engine.attachSurface(holder.surface, width, height)
            }

            override fun surfaceDestroyed(holder: SurfaceHolder) {
                engine.detachSurface(holder.surface)
            }
        }
        surfaceView.holder.addCallback(callback)
        onDispose {
            surfaceView.holder.removeCallback(callback)
            engine.detachSurface(surfaceView.holder.surface)
        }
    }

    // Temporary render loop for preview testing
    LaunchedEffect(engine) {
        while (isActive) {
            engine.renderFrame()
            delay(16) // ~60 FPS
        }
    }

    AndroidView(
        factory = { surfaceView },
        modifier = modifier.fillMaxSize()
    )
}
