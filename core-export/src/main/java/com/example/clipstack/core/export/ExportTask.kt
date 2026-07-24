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
        val trimEndFrac: Float = 1f,
        val useHardwareAcceleration: Boolean = true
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
            frameRate = config.fps,
            useHardwareAcceleration = config.useHardwareAcceleration
        )
        val engine = CompositionEngine(context)

        try {
            encoder.prepare(muxer)
            engine.attachSurface(encoder.getInputSurface(), config.width, config.height)

            delay(GL_INIT_DELAY_MS)

            engine.loadVideo(config.mainVideoUri)
            config.gameplayVideoUri?.let { engine.addGameplayVideo(it) }
            engine.setLayout(config.layout)
            config.subtitles.forEach { engine.addSubtitle(it.text) }

            delay(DECODER_WARMUP_DELAY_MS)

            val frameCount = (exportDurationMs / 1000.0 * config.fps).toInt().coerceAtLeast(1)
            val frameDurationUs = MICROSECONDS_PER_SECOND / config.fps

            engine.seekTo(trimStartMs)
            delay(SEEK_SETTLE_DELAY_MS)

            for (i in 0 until frameCount) {
                val frameTimeMs = trimStartMs + (i * 1000L / config.fps)
                val presentationUs = i.toLong() * frameDurationUs

                engine.seekTo(frameTimeMs)
                delay(FRAME_DECODE_YIELD_MS)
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
        // Timing constants for GL/decoder synchronization
        private const val GL_INIT_DELAY_MS = 300L
        private const val DECODER_WARMUP_DELAY_MS = 500L
        private const val SEEK_SETTLE_DELAY_MS = 200L
        private const val FRAME_DECODE_YIELD_MS = 8L
        private const val MICROSECONDS_PER_SECOND = 1_000_000L
    }
}
