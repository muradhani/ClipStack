package com.example.clipstack.core.export

import android.content.Context
import android.graphics.Bitmap
import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.FrameDropEffect
import androidx.media3.effect.MatrixTransformation
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.OverlaySettings
import androidx.media3.effect.Presentation
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.Transformer.Listener
import androidx.media3.transformer.Effects
import androidx.media3.transformer.VideoEncoderSettings
import com.example.clipstack.core.renderer.TextTextureGenerator
import com.example.clipstack.domain.LayoutType
import com.example.clipstack.domain.Subtitle
import com.example.clipstack.domain.ExportConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import com.google.common.collect.ImmutableList
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

@OptIn(UnstableApi::class)
class TransformerExportTask(
    private val context: Context,
    private val config: ExportConfig,
    private val outputPath: String
) {

    suspend fun execute(onProgress: (Float) -> Unit): ExportResult = withContext(Dispatchers.Main) {
        val timeline = config.timeline
        val mainUri = config.mainVideoUri
        val gpUri = timeline.gameplayVideo?.uri
        val musicUri = config.musicUri

        val encoderFactory = DefaultEncoderFactory.Builder(context)
            .setRequestedVideoEncoderSettings(
                VideoEncoderSettings.Builder()
                    .setBitrate(config.bitRate)
                    .build()
            )
            .build()

        val transformer = Transformer.Builder(context)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .setEncoderFactory(encoderFactory)
            .build()

        // 1. Calculate Trim
        // Reading metadata opens the file, which must not happen on the main
        // thread that Transformer requires the rest of this method to run on.
        val totalDurationUs = withContext(Dispatchers.IO) { getVideoDurationUs(mainUri) }
        // A failed metadata read returns 0; clipping to 0..0 would export an
        // empty file, so fall back to the untrimmed video.
        val hasDuration = totalDurationUs > 0L
        val trimStartUs = if (hasDuration) (config.trimStartFrac * totalDurationUs).toLong() else 0L
        val trimEndUs = if (hasDuration) (config.trimEndFrac * totalDurationUs).toLong() else 0L
        val isTrimmed = hasDuration && trimEndUs > trimStartUs

        // 2. Build Main Sequence
        val mainEffects = mutableListOf<Effect>()
        
        // Layout for Main
        applyLayoutEffects(mainEffects, timeline.layout, isMain = true)
        
        val mainItem = MediaItem.Builder()
            .setUri(mainUri)
            .apply {
                if (isTrimmed) {
                    setClippingConfiguration(
                        MediaItem.ClippingConfiguration.Builder()
                            .setStartPositionUs(trimStartUs)
                            .setEndPositionUs(trimEndUs)
                            .build()
                    )
                }
            }
            .build()
            
        val mainEditedItem = EditedMediaItem.Builder(mainItem)
            .setRemoveAudio(config.mainVolume == 0f)
            .setEffects(
                Effects(
                    if (config.mainVolume > 0f && config.mainVolume != 1f) {
                        ImmutableList.of(createAudioProcessor(config.mainVolume))
                    } else {
                        ImmutableList.of()
                    },
                    ImmutableList.copyOf(mainEffects)
                )
            )
            .build()
        
        val sequences = mutableListOf<EditedMediaItemSequence>()
        // The main video is the only non-looping sequence, which makes it the
        // one that decides the export duration.
        sequences.add(EditedMediaItemSequence.Builder(mainEditedItem).build())

        // 3. Gameplay Sequence
        // Skipped entirely in FULL_SCREEN: the gameplay track is neither visible
        // (it sits behind the full-bleed main video) nor audible (the preview
        // hard-mutes gameplay in every layout, and the export now matches), so
        // including it would decode a whole second video for nothing.
        if (gpUri != null && timeline.layout != LayoutType.FULL_SCREEN) {
            val gpEffects = mutableListOf<Effect>()
            applyLayoutEffects(gpEffects, timeline.layout, isMain = false)

            val gpItem = MediaItem.fromUri(gpUri)
            val gpEditedItem = EditedMediaItem.Builder(gpItem)
                .setRemoveAudio(config.gameplayVolume == 0f)
                .setEffects(
                    Effects(
                        if (config.gameplayVolume > 0f && config.gameplayVolume != 1f) {
                            ImmutableList.of(createAudioProcessor(config.gameplayVolume))
                        } else {
                            ImmutableList.of()
                        },
                        ImmutableList.copyOf(gpEffects)
                    )
                )
                .build()
            // Looping keeps a short gameplay clip covering the whole video, and
            // stops a long one from padding the export with dead frames.
            sequences.add(
                EditedMediaItemSequence.Builder(gpEditedItem)
                    .setIsLooping(true)
                    .build()
            )
        }

        // 4. Music Sequence
        // Skipped when muted: setRemoveVideo(true) + setRemoveAudio(true) trips
        // EditedMediaItem's "Audio and video cannot both be removed" check and
        // fails the whole export. A silent track adds nothing anyway.
        if (musicUri != null && config.musicVolume > 0f) {
            val musicItem = MediaItem.fromUri(musicUri)
            val musicEditedItem = EditedMediaItem.Builder(musicItem)
                .setRemoveVideo(true)
                .setEffects(
                    Effects(
                        if (config.musicVolume != 1f) {
                            ImmutableList.of(createAudioProcessor(config.musicVolume))
                        } else {
                            ImmutableList.of()
                        },
                        ImmutableList.of()
                    )
                )
                .build()
            // Without looping, a track longer than the video would stretch the
            // export to the length of the song.
            sequences.add(
                EditedMediaItemSequence.Builder(musicEditedItem)
                    .setIsLooping(true)
                    .build()
            )
        }

        // 5. Global Effects (Resolution + FPS + Subtitles + Watermark)
        val compositionEffects = mutableListOf<Effect>()

        // Apply requested resolution
        compositionEffects.add(
            Presentation.createForWidthAndHeight(
                config.width,
                config.height,
                Presentation.LAYOUT_SCALE_TO_FIT
            )
        )

        // Apply requested frame rate
        compositionEffects.add(FrameDropEffect.createDefaultFrameDropEffect(config.fps.toFloat()))

        // Subtitle timings are absolute positions in the source video, but
        // clipping re-bases the composition timeline to zero, so they have to be
        // shifted by the trim offset or every caption lands late.
        val trimStartMs = trimStartUs / 1000L
        val trimEndMs = if (isTrimmed) trimEndUs / 1000L else Long.MAX_VALUE
        val shiftedSubtitles = timeline.subtitles.mapNotNull { it.shiftedInto(trimStartMs, trimEndMs) }

        // The watermark spans the whole output, so it is added after shifting.
        val subtitles = if (config.isPro) {
            shiftedSubtitles
        } else {
            shiftedSubtitles + getWatermark()
        }

        if (subtitles.isNotEmpty()) {
            compositionEffects.add(createSubtitleEffect(subtitles))
        }

        val composition = Composition.Builder(sequences)
            .setHdrMode(Composition.HDR_MODE_KEEP_HDR)
            .setEffects(Effects(ImmutableList.of(), ImmutableList.copyOf(compositionEffects)))
            .build()

        // Start polling progress in a separate coroutine
        val progressJob = launch {
            val progressHolder = androidx.media3.transformer.ProgressHolder()
            while (isActive) {
                val state = transformer.getProgress(progressHolder)
                if (state != Transformer.PROGRESS_STATE_WAITING_FOR_AVAILABILITY) {
                    onProgress(progressHolder.progress / 100f)
                }
                delay(200)
            }
        }

        val result = suspendCancellableCoroutine<ExportResult> { continuation ->
            val listener = object : Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    if (continuation.isActive) continuation.resume(exportResult)
                }

                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                    if (continuation.isActive) continuation.resumeWithException(exportException)
                }
            }
            transformer.addListener(listener)
            
            continuation.invokeOnCancellation {
                transformer.cancel()
            }
            
            transformer.start(composition, outputPath)
        }

        progressJob.cancel()
        result
    }

    private fun createAudioProcessor(volume: Float): AudioProcessor {
        val processor = ChannelMixingAudioProcessor()
        for (i in 1..6) {
            processor.putChannelMixingMatrix(ChannelMixingMatrix.create(i, i).scaleBy(volume))
        }
        return processor
    }

    private fun applyLayoutEffects(effects: MutableList<Effect>, layout: LayoutType, isMain: Boolean) {
        // FULL_SCREEN needs no transform: the main video fills the frame and the
        // gameplay sequence is not part of the composition at all.
        if (layout == LayoutType.FULL_SCREEN) return
        if (layout == LayoutType.PICTURE_IN_PICTURE && isMain) return

        effects.add(MatrixTransformation { _ ->
            val matrix = android.graphics.Matrix()
            when (layout) {
                LayoutType.FULL_SCREEN -> Unit
                LayoutType.TOP_BOTTOM -> {
                    matrix.postScale(1f, 0.5f)
                    val translateY = if (isMain) 0.5f else -0.5f
                    matrix.postTranslate(0f, translateY)
                }
                LayoutType.LEFT_RIGHT -> {
                    matrix.postScale(0.5f, 1f)
                    val translateX = if (isMain) -0.5f else 0.5f
                    matrix.postTranslate(translateX, 0f)
                }
                LayoutType.PICTURE_IN_PICTURE -> {
                    matrix.postScale(0.3f, 0.3f)
                    matrix.postTranslate(0.6f, -0.6f)
                }
            }
            matrix
        })
    }

    private fun createSubtitleEffect(subtitles: List<Subtitle>): OverlayEffect {
        val generator = TextTextureGenerator()
        val overlays = ImmutableList.builder<androidx.media3.effect.TextureOverlay>()
        
        // Use 720p as reference for "standard" font sizes
        val scaleFactor = config.height / 720f
        
        subtitles.forEach { sub ->
            val scaledSub = sub.copy(fontSize = sub.fontSize * scaleFactor)
            val bitmap = generator.generateBitmap(scaledSub)
            val fitScale = fitScale(
                bitmap.width.toFloat() / config.width,
                bitmap.height.toFloat() / config.height,
                sub.widthFraction,
                sub.heightFraction
            )
            // Media3 OverlaySettings uses normalized coordinates (-1 to 1)
            // Subtitle positionX/Y are 0 to 1.
            val x = (sub.positionX * 2f) - 1f
            val y = 1f - (sub.positionY * 2f)
            
            // Fix overflow for Long.MAX_VALUE endTimeMs
            val endTimeUs = if (sub.endTimeMs > Long.MAX_VALUE / 1000L) {
                Long.MAX_VALUE
            } else {
                sub.endTimeMs * 1000L
            }

            overlays.add(TimedBitmapOverlay(
                bitmap,
                x, y,
                fitScale,
                sub.startTimeMs * 1000L,
                endTimeUs
            ))
        }
        
        return OverlayEffect(overlays.build())
    }

    private class TimedBitmapOverlay(
        private val bitmap: Bitmap,
        private val anchorX: Float,
        private val anchorY: Float,
        private val scale: Float,
        private val startTimeUs: Long,
        private val endTimeUs: Long
    ) : BitmapOverlay() {
        override fun getBitmap(presentationTimeUs: Long): Bitmap = bitmap
        
        override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings {
            val alpha = if (presentationTimeUs in startTimeUs..endTimeUs) 1f else 0f
            return OverlaySettings.Builder()
                .setBackgroundFrameAnchor(anchorX, anchorY)
                .setScale(scale, scale)
                .setAlphaScale(alpha)
                .build()
        }
    }

    private fun getWatermark(): Subtitle = Subtitle(
        id = "watermark",
        text = "Made with Reelo",
        startTimeMs = 0,
        endTimeMs = Long.MAX_VALUE,
        color = android.graphics.Color.argb(160, 255, 255, 255),
        strokeColor = android.graphics.Color.TRANSPARENT,
        fontSize = 40f,
        positionX = 0.5f,
        positionY = 0.90f,
        widthFraction = 0.8f,
        heightFraction = 0.06f
    )

    private fun getVideoDurationUs(uri: android.net.Uri): Long {
        val retriever = android.media.MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val durationStr = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)
            (durationStr?.toLongOrNull() ?: 0L) * 1000L
        } catch (e: Exception) {
            android.util.Log.e("TransformerExport", "Failed to get duration for $uri", e)
            0L
        } finally {
            retriever.release()
        }
    }

    private companion object {
        /**
         * Rebases a subtitle onto the trimmed timeline.
         *
         * Returns null when the subtitle falls entirely outside the kept range,
         * so captions belonging to cut-away footage do not reappear at the start
         * of the export.
         */
        fun Subtitle.shiftedInto(trimStartMs: Long, trimEndMs: Long): Subtitle? =
            shiftSubtitleIntoTrim(this, trimStartMs, trimEndMs)
    }
}

/**
 * Shrink-to-fit factor (<= 1) so a caption stays within its width/height
 * fractions of the frame, mirroring what the editor preview does.
 */
internal fun fitScale(
    widthFrac: Float,
    heightFrac: Float,
    maxWidthFrac: Float,
    maxHeightFrac: Float
): Float {
    var scale = 1f
    if (widthFrac > maxWidthFrac) scale = maxWidthFrac / widthFrac
    if (heightFrac * scale > maxHeightFrac) scale = maxHeightFrac / heightFrac
    return scale
}

/**
 * Rebases [subtitle] from source-video time onto the trimmed export timeline.
 *
 * Clipping re-bases the composition timeline to zero, while subtitle timings are
 * absolute positions in the source, so every caption has to move back by the
 * trim offset. Returns null when the subtitle lies entirely outside the kept
 * range.
 */
internal fun shiftSubtitleIntoTrim(
    subtitle: Subtitle,
    trimStartMs: Long,
    trimEndMs: Long
): Subtitle? {
    if (subtitle.endTimeMs <= trimStartMs) return null
    if (trimEndMs != Long.MAX_VALUE && subtitle.startTimeMs >= trimEndMs) return null

    val newStart = (subtitle.startTimeMs - trimStartMs).coerceAtLeast(0L)
    val newEnd = if (subtitle.endTimeMs == Long.MAX_VALUE) {
        Long.MAX_VALUE
    } else {
        val clamped = if (trimEndMs == Long.MAX_VALUE) {
            subtitle.endTimeMs
        } else {
            minOf(subtitle.endTimeMs, trimEndMs)
        }
        (clamped - trimStartMs).coerceAtLeast(0L)
    }
    return subtitle.copy(startTimeMs = newStart, endTimeMs = newEnd)
}
