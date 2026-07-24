package com.example.clipstack.core.export

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import com.example.clipstack.core.renderer.CompositionEngine
import com.example.clipstack.domain.LayoutType
import com.example.clipstack.domain.Subtitle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Orchestrates the offline rendering and encoding process.
 *
 * Creates a dedicated [CompositionEngine] that renders into the encoder's
 * input surface.  Each frame is rendered synchronously via
 * [CompositionEngine.renderFrameBlocking] so the encoder can drain
 * immediately after.
 */
class ExportTask(
    private val context: Context,
    private val config: ExportConfig,
    private val outputPath: String
) {

    data class ExportConfig(
        val width: Int,
        val height: Int,
        val fps: Int,
        val bitRate: Int,
        val mainVideoUri: Uri,
        val gameplayVideoUri: Uri? = null,
        val layout: LayoutType = LayoutType.FULL_SCREEN,
        val subtitles: List<Subtitle> = emptyList(),
        val trimStartFrac: Float = 0f,
        val trimEndFrac: Float = 1f
    )

    suspend fun execute(onProgress: (Float) -> Unit) = withContext(Dispatchers.Default) {
        val totalDurationMs = getVideoDuration(config.mainVideoUri)
        val trimStartMs = (config.trimStartFrac * totalDurationMs).toLong()
        val trimEndMs = (config.trimEndFrac * totalDurationMs).toLong()
        val exportDurationMs = (trimEndMs - trimStartMs).coerceAtLeast(1L)

        val muxer = Muxer(outputPath)
        val encoder = VideoEncoder(
            config.width, config.height,
            bitRate = config.bitRate,
            frameRate = config.fps
        )
        val engine = CompositionEngine(context)

        try {
            encoder.prepare(muxer)
            engine.attachSurface(encoder.getInputSurface(), config.width, config.height)

            // Allow the GL context and surface to initialise
            delay(300)

            // Load the project's media into the offline engine
            engine.loadVideo(config.mainVideoUri)
            config.gameplayVideoUri?.let { engine.addGameplayVideo(it) }
            engine.setLayout(config.layout)
            config.subtitles.forEach { engine.addSubtitle(it.text) }

            // Wait for decoders to start producing frames
            delay(500)

            val frameCount = (exportDurationMs / 1000.0 * config.fps).toInt().coerceAtLeast(1)
            val frameDurationUs = 1_000_000L / config.fps

            // Seek to the first frame so the decoder has time to produce it
            engine.seekTo(trimStartMs)
            delay(200)

            for (i in 0 until frameCount) {
                val frameTimeMs = trimStartMs + (i * 1000L / config.fps)
                val presentationUs = i.toLong() * frameDurationUs

                engine.seekTo(frameTimeMs)
                // Brief yield so the decoder thread can decode the next frame
                delay(8)
                engine.renderFrameBlocking(presentationUs * 1000L)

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

    private fun getVideoDuration(uri: Uri): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val durationStr = retriever.extractMetadata(
                MediaMetadataRetriever.METADATA_KEY_DURATION
            )
            durationStr?.toLongOrNull() ?: DEFAULT_DURATION_MS
        } catch (e: Exception) {
            Log.w(TAG, "Could not read video duration, using default", e)
            DEFAULT_DURATION_MS
        } finally {
            try { retriever.release() } catch (_: Exception) {}
        }
    }

    companion object {
        private const val TAG = "ExportTask"
        private const val DEFAULT_DURATION_MS = 10_000L
    }
}
