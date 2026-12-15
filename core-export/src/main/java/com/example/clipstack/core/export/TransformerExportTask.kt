package com.example.clipstack.core.export

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaCodecInfo
import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.util.Clock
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
import androidx.media3.effect.VideoCompositorSettings
import androidx.media3.common.util.Size
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultAssetLoaderFactory
import androidx.media3.transformer.DefaultDecoderFactory
import androidx.media3.transformer.EncoderSelector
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
import kotlinx.coroutines.coroutineScope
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

        // 1. Probe sources
        // Reading metadata opens the files, which must not happen on the main
        // thread that Transformer requires the rest of this method to run on.
        val mainInfo = withContext(Dispatchers.IO) { probeVideo(mainUri) }
        val gpInfo = if (gpUri != null) withContext(Dispatchers.IO) { probeVideo(gpUri) } else null

        // The output can't be smoother than the main video, so a 60 fps request on a
        // 30 fps source would only waste bitrate; scale the budget to what is really encoded.
        val sourceFps = mainInfo?.frameRate ?: 0f
        val bitRate = effectiveBitrate(config.bitRate, config.fps, sourceFps)

        val totalDurationUs = mainInfo?.durationUs ?: 0L
        // A failed metadata read returns 0; clipping to 0..0 would export an
        // empty file, so fall back to the untrimmed video.
        val hasDuration = totalDurationUs > 0L
        val trimStartUs = if (hasDuration) (config.trimStartFrac * totalDurationUs).toLong() else 0L
        val trimEndUs = if (hasDuration) (config.trimEndFrac * totalDurationUs).toLong() else 0L
        val isTrimmed = hasDuration && trimEndUs > trimStartUs
        val trimStartMs = trimStartUs / 1000L
        val trimEndMs = if (isTrimmed) trimEndUs / 1000L else Long.MAX_VALUE

        // 2. Layout
        // Gameplay is skipped entirely in FULL_SCREEN: it is neither visible
        // (the preview hides it) nor audible (the preview hard-mutes gameplay
        // in every layout), so decoding a second video would be wasted work.
        val gameplayEnabled = gpUri != null && timeline.layout != LayoutType.FULL_SCREEN
        val regions = layoutRegions(timeline.layout)
        // Split layouts fill each half edge to edge (cropping the overflow), exactly like
        // the preview; the other layouts keep the whole frame and letterbox it.
        val fillRegions = layoutFillsRegions(timeline.layout)
        val regionFit = if (fillRegions) Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP else Presentation.LAYOUT_STRETCH_TO_FIT
        val mainFit = if (fillRegions) {
            regionSize(regions.main, config.width, config.height)
        } else {
            fitInto(mainInfo, regions.main, config.width, config.height)
        }
        val gpFit = if (gameplayEnabled) {
            val region = checkNotNull(regions.gameplay)
            if (fillRegions) {
                regionSize(region, config.width, config.height)
            } else {
                fitInto(gpInfo, region, config.width, config.height)
            }
        } else {
            null
        }

        // 3. Main Sequence
        val mainEffects = mutableListOf<Effect>()
        if (gameplayEnabled) {
            // Each stream is scaled to its aspect-fit size here; the compositor
            // then places it at its region's centre.
            mainEffects.add(Presentation.createForWidthAndHeight(mainFit.width, mainFit.height, regionFit))
        }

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

        // The main video is the only non-looping video sequence, which makes it
        // the one that decides the export duration.
        val mainSequence = EditedMediaItemSequence.Builder(mainEditedItem).build()

        // 4. Gameplay Sequence
        val gameplaySequence = if (gameplayEnabled) {
            val gpEffects = {
                Effects(
                    if (config.gameplayVolume > 0f && config.gameplayVolume != 1f) {
                        ImmutableList.of(createAudioProcessor(config.gameplayVolume))
                    } else {
                        ImmutableList.of()
                    },
                    ImmutableList.of<Effect>(
                        Presentation.createForWidthAndHeight(
                            checkNotNull(gpFit).width,
                            gpFit.height,
                            regionFit
                        )
                    )
                )
            }
            fun gpItem(clip: MediaItem.ClippingConfiguration? = null): EditedMediaItem =
                EditedMediaItem.Builder(
                    MediaItem.Builder()
                        .setUri(checkNotNull(gpUri))
                        .apply { if (clip != null) setClippingConfiguration(clip) }
                        .build()
                )
                    .setRemoveAudio(config.gameplayVolume == 0f)
                    .setEffects(gpEffects())
                    .build()

            val gpVisibleStartUs = (config.gameplayStartFrac * totalDurationUs).toLong() - trimStartUs
            val exportDurationUs = if (isTrimmed) trimEndUs - trimStartUs else totalDurationUs
            val explicitItems = gameplayLoopPlan(
                gpDurationUs = gpInfo?.durationUs ?: 0L,
                visibleStartUs = gpVisibleStartUs,
                exportDurationUs = exportDurationUs
            )
            if (explicitItems != null) {
                // The clip has to start from its own beginning where it becomes visible, so the
                // loop is laid out as explicit items with the first one entered part-way through.
                EditedMediaItemSequence.Builder(
                    explicitItems.map { piece ->
                        gpItem(
                            if (piece.isWhole) {
                                null
                            } else {
                                MediaItem.ClippingConfiguration.Builder()
                                    .setStartPositionUs(piece.startUs)
                                    .setEndPositionUs(piece.endUs)
                                    .build()
                            }
                        )
                    }
                ).build()
            } else {
                // Unknown or tiny durations: loop the clip from its beginning instead.
                EditedMediaItemSequence.Builder(gpItem())
                    .setIsLooping(true)
                    .build()
            }
        } else {
            null
        }

        // The compositor draws the first sequence on top. Picture-in-picture
        // needs the small gameplay window above the full-frame main video;
        // every other layout has disjoint regions, so the order is free.
        val sequences = mutableListOf<EditedMediaItemSequence>()
        val gameplayIndex: Int
        val mainIndex: Int
        if (gameplaySequence != null && timeline.layout == LayoutType.PICTURE_IN_PICTURE) {
            sequences.add(gameplaySequence)
            sequences.add(mainSequence)
            gameplayIndex = 0
            mainIndex = 1
        } else {
            sequences.add(mainSequence)
            mainIndex = 0
            if (gameplaySequence != null) {
                sequences.add(gameplaySequence)
                gameplayIndex = 1
            } else {
                gameplayIndex = -1
            }
        }

        // 5. Music Sequence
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

        // 6. Global Effects (Resolution + FPS + Subtitles + Watermark)
        val compositionEffects = mutableListOf<Effect>()

        // Single-stream exports are scaled to fit (letterboxed) here. With a
        // compositor the canvas is already the output size, so this is a no-op.
        compositionEffects.add(
            Presentation.createForWidthAndHeight(
                config.width,
                config.height,
                Presentation.LAYOUT_SCALE_TO_FIT
            )
        )

        // Only needed when the source is faster than the target; otherwise the drop
        // effect just risks uneven frame spacing on e.g. 29.97 fps footage.
        if (sourceFps <= 0f || sourceFps > config.fps + FPS_TOLERANCE) {
            compositionEffects.add(FrameDropEffect.createDefaultFrameDropEffect(config.fps.toFloat()))
        }

        // Subtitle timings are absolute positions in the source video, but
        // clipping re-bases the composition timeline to zero, so they have to be
        // shifted by the trim offset or every caption lands late. Captions are
        // first limited to the subtitle track's own range.
        val subRangeStartMs = (config.subtitleStartFrac * totalDurationUs / 1000L).toLong()
        val subRangeEndMs = if (config.subtitleEndFrac >= 1f) {
            Long.MAX_VALUE
        } else {
            (config.subtitleEndFrac * totalDurationUs / 1000L).toLong()
        }
        val shiftedSubtitles = timeline.subtitles
            .mapNotNull { clipSubtitleToRange(it, subRangeStartMs, subRangeEndMs) }
            .mapNotNull { it.shiftedInto(trimStartMs, trimEndMs) }

        // The watermark spans the whole output, so it is added after shifting.
        val subtitles = if (config.isPro) {
            shiftedSubtitles
        } else {
            shiftedSubtitles + getWatermark()
        }

        if (subtitles.isNotEmpty()) {
            compositionEffects.add(createSubtitleEffect(subtitles))
        }

        val compositionBuilder = Composition.Builder(sequences)
            // The compositor cannot mix HDR inputs, and an H.264 encoder cannot
            // carry HDR, so always tone-map to SDR.
            .setHdrMode(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL)
            .setEffects(Effects(ImmutableList.of(), ImmutableList.copyOf(compositionEffects)))
        if (gameplayEnabled) {
            val gpVisibleStartUs = (config.gameplayStartFrac * totalDurationUs).toLong() - trimStartUs
            val gpVisibleEndUs = if (config.gameplayEndFrac >= 1f) {
                Long.MAX_VALUE
            } else {
                (config.gameplayEndFrac * totalDurationUs).toLong() - trimStartUs
            }
            compositionBuilder.setVideoCompositorSettings(
                LayoutCompositorSettings(
                    outputWidth = config.width,
                    outputHeight = config.height,
                    mainIndex = mainIndex,
                    mainRegion = regions.main,
                    gameplayIndex = gameplayIndex,
                    gameplayRegion = checkNotNull(regions.gameplay),
                    gameplayVisibleStartUs = gpVisibleStartUs,
                    gameplayVisibleEndUs = gpVisibleEndUs
                )
            )
        }
        val composition = compositionBuilder.build()

        val exportDurationUs = if (isTrimmed) trimEndUs - trimStartUs else totalDurationUs
        val wantHevc = config.useHevc && hasHevcEncoder()
        val attempts = encoderAttempts(wantHevc, config.useHardwareAcceleration)
        var attemptIndex = 0
        while (true) {
            val attempt = attempts[attemptIndex]
            val transformer = buildTransformer(attempt, bitRate)
            try {
                return@withContext runTransformer(transformer, composition, bitRate, exportDurationUs, onProgress)
            } catch (e: ExportException) {
                attemptIndex++
                if (!isEncoderFailure(e.errorCode) || attemptIndex >= attempts.size) throw e
                android.util.Log.w(
                    "TransformerExport",
                    "Encoder setup $attempt failed (${e.errorCodeName}); retrying with ${attempts[attemptIndex]}",
                    e
                )
                java.io.File(outputPath).delete()
            }
        }
        @Suppress("UNREACHABLE_CODE")
        error("unreachable")
    }

    private fun buildTransformer(attempt: EncoderAttempt, bitRate: Int): Transformer {
        val encoderSettings = VideoEncoderSettings.Builder()
            .setBitrate(if (attempt.hevc) (bitRate * HEVC_BITRATE_SCALE).toInt() else bitRate)
            .apply {
                // Constant bitrate makes the chosen quality preset predictable; the default
                // variable mode can overshoot or undershoot the target by a large factor.
                if (attempt.cbr) setBitrateMode(MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR)
            }
            .build()
        val encoderFactory = DefaultEncoderFactory.Builder(context)
            .setRequestedVideoEncoderSettings(encoderSettings)
            .setVideoEncoderSelector(codecSelector(attempt.hardware))
            .build()

        val builder = Transformer.Builder(context)
            .setVideoMimeType(if (attempt.hevc) MimeTypes.VIDEO_H265 else MimeTypes.VIDEO_H264)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .setEncoderFactory(encoderFactory)
        if (!attempt.hardware) {
            builder.setAssetLoaderFactory(
                DefaultAssetLoaderFactory(
                    context,
                    DefaultDecoderFactory.Builder(context)
                        .setMediaCodecSelector(softwareFirstDecoderSelector)
                        .build(),
                    Clock.DEFAULT
                )
            )
        }
        return builder.build()
    }

    private suspend fun runTransformer(
        transformer: Transformer,
        composition: Composition,
        bitRate: Int,
        exportDurationUs: Long,
        onProgress: (Float) -> Unit
    ): ExportResult = coroutineScope {
        // Looping inputs (the music track) make Transformer report no progress at all, so when
        // it does not, estimate from how much of the expected file size has been written.
        val expectedBytes = if (exportDurationUs > 0L) {
            (bitRate + AUDIO_BITRATE) / 8.0 * exportDurationUs / 1_000_000.0
        } else {
            0.0
        }
        val progressJob = launch {
            val progressHolder = androidx.media3.transformer.ProgressHolder()
            var shown = 0f
            while (isActive) {
                val state = transformer.getProgress(progressHolder)
                val next = when (state) {
                    Transformer.PROGRESS_STATE_AVAILABLE -> progressHolder.progress / 100f
                    Transformer.PROGRESS_STATE_UNAVAILABLE ->
                        if (expectedBytes > 0.0) {
                            (java.io.File(outputPath).length() / expectedBytes).toFloat()
                                .coerceAtMost(ESTIMATED_PROGRESS_CAP)
                        } else {
                            null
                        }
                    else -> null
                }
                if (next != null) {
                    shown = maxOf(shown, next)
                    onProgress(shown)
                }
                delay(200)
            }
        }

        try {
            suspendCancellableCoroutine<ExportResult> { continuation ->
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
        } finally {
            progressJob.cancel()
        }
    }

    private fun createAudioProcessor(volume: Float): AudioProcessor {
        val processor = ChannelMixingAudioProcessor()
        for (i in 1..6) {
            processor.putChannelMixingMatrix(ChannelMixingMatrix.create(i, i).scaleBy(volume))
        }
        return processor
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

    private fun probeVideo(uri: android.net.Uri): VideoInfo? {
        val retriever = android.media.MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            fun key(k: Int) = retriever.extractMetadata(k)?.toIntOrNull() ?: 0
            val rotation = key(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
            val rawWidth = key(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
            val rawHeight = key(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
            val swap = rotation == 90 || rotation == 270
            val durationMs = retriever
                .extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            val frameCount = retriever
                .extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)
                ?.toLongOrNull() ?: 0L
            VideoInfo(
                width = if (swap) rawHeight else rawWidth,
                height = if (swap) rawWidth else rawHeight,
                durationUs = durationMs * 1000L,
                frameRate = if (durationMs > 0 && frameCount > 0) frameCount * 1000f / durationMs else 0f
            )
        } catch (e: Exception) {
            android.util.Log.e("TransformerExport", "Failed to probe $uri", e)
            null
        } finally {
            retriever.release()
        }
    }

    private companion object {
        /** Slack for sources reporting e.g. 29.97 against a 30 fps request. */
        const val FPS_TOLERANCE = 1.5f
        const val AUDIO_BITRATE = 128_000
        const val ESTIMATED_PROGRESS_CAP = 0.97f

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

internal data class VideoInfo(
    val width: Int,
    val height: Int,
    val durationUs: Long,
    /** Average frames per second, or 0 when unknown. */
    val frameRate: Float = 0f,
)

/** A layout region: centre in NDC (-1..1, y up) and size as a fraction of the canvas. */
internal data class LayoutRegion(
    val centerX: Float,
    val centerY: Float,
    val widthFrac: Float,
    val heightFrac: Float
)

internal data class LayoutRegions(val main: LayoutRegion, val gameplay: LayoutRegion?)

private val FULL_FRAME = LayoutRegion(0f, 0f, 1f, 1f)

/** Mirrors the regions used by the editor preview (LayoutMatrixCalculator). */
internal fun layoutRegions(layout: LayoutType): LayoutRegions = when (layout) {
    LayoutType.FULL_SCREEN -> LayoutRegions(FULL_FRAME, null)
    LayoutType.TOP_BOTTOM -> LayoutRegions(
        LayoutRegion(0f, 0.5f, 1f, 0.5f),
        LayoutRegion(0f, -0.5f, 1f, 0.5f)
    )
    LayoutType.LEFT_RIGHT -> LayoutRegions(
        LayoutRegion(-0.5f, 0f, 0.5f, 1f),
        LayoutRegion(0.5f, 0f, 0.5f, 1f)
    )
    LayoutType.PICTURE_IN_PICTURE -> LayoutRegions(
        FULL_FRAME,
        LayoutRegion(0.6f, -0.6f, 0.3f, 0.3f)
    )
}

/**
 * Bitrate budget for the frame rate that will really be encoded: a source slower than the
 * requested rate is not upsampled, so it needs proportionally less data (never below half).
 */
fun effectiveBitrate(requestedBitrate: Int, requestedFps: Int, sourceFps: Float): Int {
    if (sourceFps <= 0f || requestedFps <= 0 || sourceFps >= requestedFps) return requestedBitrate
    return (requestedBitrate * (sourceFps / requestedFps).coerceAtLeast(0.5f)).toInt()
}

/** Layouts whose videos fill their half of the canvas; mirrors the editor preview. */
internal fun layoutFillsRegions(layout: LayoutType): Boolean =
    layout == LayoutType.TOP_BOTTOM || layout == LayoutType.LEFT_RIGHT

/** Pixel size of [region] on a [canvasWidth] x [canvasHeight] frame, kept even for the encoder. */
internal fun regionSize(region: LayoutRegion, canvasWidth: Int, canvasHeight: Int): Size =
    Size(
        (region.widthFrac * canvasWidth).toInt().coerceAtLeast(2),
        (region.heightFrac * canvasHeight).toInt().coerceAtLeast(2)
    )

/**
 * Largest size with the video's aspect ratio that fits inside [region] of a
 * [canvasWidth] x [canvasHeight] frame. Unknown dimensions fill the region.
 */
internal fun fitInto(
    video: VideoInfo?,
    region: LayoutRegion,
    canvasWidth: Int,
    canvasHeight: Int
): Size {
    val regionSize = regionSize(region, canvasWidth, canvasHeight)
    val regionW = regionSize.width
    val regionH = regionSize.height
    if (video == null || video.width <= 0 || video.height <= 0) return regionSize
    val scale = minOf(regionW.toFloat() / video.width, regionH.toFloat() / video.height)
    return Size(
        (video.width * scale).toInt().coerceIn(2, regionW),
        (video.height * scale).toInt().coerceIn(2, regionH)
    )
}

/**
 * Places the main and gameplay streams on an output-sized canvas, each centred
 * in its layout region. The gameplay stream is hidden outside its visible range.
 */
internal class LayoutCompositorSettings(
    private val outputWidth: Int,
    private val outputHeight: Int,
    private val mainIndex: Int,
    private val mainRegion: LayoutRegion,
    private val gameplayIndex: Int,
    private val gameplayRegion: LayoutRegion,
    private val gameplayVisibleStartUs: Long,
    private val gameplayVisibleEndUs: Long
) : VideoCompositorSettings {

    override fun getOutputSize(inputSizes: List<Size>): Size = Size(outputWidth, outputHeight)

    override fun getOverlaySettings(inputId: Int, presentationTimeUs: Long): OverlaySettings {
        val isGameplay = inputId == gameplayIndex
        val region = if (isGameplay) gameplayRegion else mainRegion
        val visible = !isGameplay ||
            presentationTimeUs in gameplayVisibleStartUs..gameplayVisibleEndUs
        return OverlaySettings.Builder()
            .setBackgroundFrameAnchor(region.centerX, region.centerY)
            .setAlphaScale(if (visible) 1f else 0f)
            .build()
    }
}

private fun isSoftwareCodec(info: android.media.MediaCodecInfo): Boolean =
    if (android.os.Build.VERSION.SDK_INT >= 29) {
        info.isSoftwareOnly
    } else {
        info.name.startsWith("OMX.google.") || info.name.startsWith("c2.android.")
    }

/** Encoders in the order to try them; software first when hardware is disabled. */
private fun codecSelector(useHardware: Boolean): EncoderSelector =
    if (useHardware) {
        EncoderSelector.DEFAULT
    } else {
        EncoderSelector { mime ->
            ImmutableList.copyOf(
                EncoderSelector.DEFAULT.selectEncoderInfos(mime)
                    .sortedBy { if (isSoftwareCodec(it)) 0 else 1 }
            )
        }
    }

private val softwareFirstDecoderSelector = MediaCodecSelector { mimeType, secure, tunneling ->
    MediaCodecSelector.DEFAULT.getDecoderInfos(mimeType, secure, tunneling)
        .sortedBy { if (it.hardwareAccelerated) 1 else 0 }
}

/** Limits [subtitle] to [rangeStartMs]..[rangeEndMs] without shifting it; null if fully outside. */
internal fun clipSubtitleToRange(subtitle: Subtitle, rangeStartMs: Long, rangeEndMs: Long): Subtitle? {
    if (subtitle.endTimeMs <= rangeStartMs) return null
    if (rangeEndMs != Long.MAX_VALUE && subtitle.startTimeMs >= rangeEndMs) return null
    return subtitle.copy(
        startTimeMs = maxOf(subtitle.startTimeMs, rangeStartMs),
        endTimeMs = if (rangeEndMs == Long.MAX_VALUE) subtitle.endTimeMs else minOf(subtitle.endTimeMs, rangeEndMs)
    )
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

internal data class EncoderAttempt(val hevc: Boolean, val cbr: Boolean, val hardware: Boolean)

/**
 * Encoder setups to try in order: what was asked for first, then progressively safer ones
 * (variable bitrate, H.264, the other hardware/software choice) for devices that reject it.
 */
internal fun encoderAttempts(hevc: Boolean, hardware: Boolean): List<EncoderAttempt> = listOf(
    EncoderAttempt(hevc, cbr = true, hardware = hardware),
    EncoderAttempt(hevc, cbr = false, hardware = hardware),
    EncoderAttempt(hevc = false, cbr = false, hardware = hardware),
    EncoderAttempt(hevc = false, cbr = false, hardware = !hardware)
).distinct()

internal fun isEncoderFailure(errorCode: Int): Boolean =
    errorCode == ExportException.ERROR_CODE_ENCODER_INIT_FAILED ||
        errorCode == ExportException.ERROR_CODE_ENCODING_FORMAT_UNSUPPORTED ||
        errorCode == ExportException.ERROR_CODE_ENCODING_FAILED

/** HEVC reaches H.264's quality at roughly this share of the bitrate. */
const val HEVC_BITRATE_SCALE = 0.7f

fun hasHevcEncoder(): Boolean =
    EncoderSelector.DEFAULT.selectEncoderInfos(MimeTypes.VIDEO_H265).isNotEmpty()

/** A stretch of the gameplay clip: the whole clip, or [startUs]..[endUs] of it. */
internal data class GameplayPiece(val startUs: Long, val endUs: Long, val clipDurationUs: Long) {
    val isWhole: Boolean get() = startUs == 0L && endUs >= clipDurationUs
}

private const val MAX_GAMEPLAY_PIECES = 40
private const val MIN_GAMEPLAY_PIECE_US = 100_000L

/**
 * Lays a looping gameplay clip out as explicit pieces that exactly cover the export, so that the
 * clip is at its own start when it becomes visible at [visibleStartUs] (export time, may be
 * negative when it became visible before the trim start). Returns null when the durations are
 * unknown or the clip is so short that it would need too many pieces.
 */
internal fun gameplayLoopPlan(
    gpDurationUs: Long,
    visibleStartUs: Long,
    exportDurationUs: Long
): List<GameplayPiece>? {
    if (gpDurationUs <= 0L || exportDurationUs <= 0L) return null
    if (exportDurationUs / gpDurationUs + 2 > MAX_GAMEPLAY_PIECES) return null
    val pieces = mutableListOf<GameplayPiece>()
    var covered = 0L
    val entry = Math.floorMod(-visibleStartUs, gpDurationUs)
    if (entry > 0L && gpDurationUs - entry >= MIN_GAMEPLAY_PIECE_US) {
        val end = minOf(gpDurationUs, entry + exportDurationUs)
        pieces += GameplayPiece(entry, end, gpDurationUs)
        covered += end - entry
    }
    while (covered < exportDurationUs) {
        val remaining = exportDurationUs - covered
        if (remaining < MIN_GAMEPLAY_PIECE_US) break
        val end = minOf(gpDurationUs, remaining)
        pieces += GameplayPiece(0L, end, gpDurationUs)
        covered += end
    }
    return pieces.ifEmpty { null }
}
