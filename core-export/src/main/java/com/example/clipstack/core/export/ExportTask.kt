package com.example.clipstack.core.export

import android.content.Context
import com.example.clipstack.core.renderer.CompositionEngine
import com.example.clipstack.domain.Project
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Orchestrates the offline rendering and encoding process.
 */
class ExportTask(
    private val context: Context,
    private val project: Project,
    private val outputPath: String
) {

    suspend fun execute(onProgress: (Float) -> Unit) = withContext(Dispatchers.Default) {
        val muxer = Muxer(outputPath)
        val encoder = VideoEncoder(project.width, project.height, frameRate = project.fps)
        val engine = CompositionEngine(context)

        try {
            encoder.prepare(muxer)
            engine.attachSurface(encoder.getInputSurface(), project.width, project.height)

            // Calculate total frames (assuming 10 seconds for now, should come from timeline)
            val durationMs = 10000L 
            val frameCount = (durationMs / 1000f * project.fps).toInt()
            val timePerFrameUs = 1000000L / project.fps

            for (i in 0 until frameCount) {
                val ptsUs = i * timePerFrameUs
                val ptsNs = ptsUs * 1000L

                // Request frame from engine
                engine.renderFrame(ptsNs)
                
                // Drain encoder
                encoder.drain(false)

                onProgress(i.toFloat() / frameCount)
            }

            encoder.drain(true)
            onProgress(1.0f)

        } finally {
            engine.release()
            encoder.release()
            muxer.release()
        }
    }
}
