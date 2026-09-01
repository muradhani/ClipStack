package com.example.clipstack.feature.editor.components

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Process-wide store of decoded frames, so re-entering the editor or toggling trim mode
 * repaints instantly instead of decoding the strip all over again.
 */
private val frameCache = object : LruCache<String, ImageBitmap>(24 * 1024 * 1024) {
    override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
}

/** Extra tiles decoded either side of the viewport so scrolling stays ahead of the eye. */
private const val PrefetchMargin = 10

private fun cacheKey(uri: Uri, msPerThumb: Long, tileWidthPx: Int, index: Int) =
    "$uri|$msPerThumb|$tileWidthPx|$index"

/**
 * Frames of a filmstrip, each held in its own state slot.
 *
 * The per-index slots matter: with a single [androidx.compose.runtime.snapshots.SnapshotStateMap]
 * every decoded frame invalidates all of its readers, so finishing one tile would
 * recompose the entire visible strip. Here a decode only invalidates the tile it belongs to.
 */
@Stable
class FilmstripFrames internal constructor(
    private val slots: List<MutableState<ImageBitmap?>>,
) {
    val size: Int get() = slots.size

    operator fun get(index: Int): ImageBitmap? = slots.getOrNull(index)?.value

    internal fun put(index: Int, image: ImageBitmap) {
        slots.getOrNull(index)?.value = image
    }

    /** Peeks without subscribing, for use off the composition. */
    internal fun isLoaded(index: Int): Boolean = slots.getOrNull(index)?.value != null
}

/**
 * Decodes filmstrip frames for [videoUri], publishing each one as soon as it is ready.
 *
 * Only tiles near the viewport are decoded, and a small pool of workers decodes them in
 * parallel. Seeking and decoding a frame costs tens of milliseconds, so decoding a whole
 * strip up front both delays the frames the user is actually looking at and starves the
 * scrolling animation. Work is therefore requested from [visibleRange] outwards and
 * abandoned as soon as it scrolls out of relevance.
 *
 * Each worker owns its own [MediaMetadataRetriever]: the class is not thread-safe, and
 * opening the video is the expensive part, so it is done once per worker rather than once
 * per frame.
 */
@Composable
fun rememberFilmstripFrames(
    videoUri: Uri?,
    thumbCount: Int,
    msPerThumb: Long,
    durationMs: Long,
    tileWidthPx: Int,
    tileHeightPx: Int,
    visibleRange: () -> IntRange,
): FilmstripFrames {
    val context = LocalContext.current

    // Seeded during composition so an already decoded strip paints on the first frame.
    val frames = remember(videoUri, msPerThumb, thumbCount, tileWidthPx, tileHeightPx) {
        FilmstripFrames(
            List(thumbCount.coerceAtLeast(0)) { index ->
                val cached = if (videoUri != null && tileWidthPx > 0) {
                    frameCache.get(cacheKey(videoUri, msPerThumb, tileWidthPx, index))
                } else {
                    null
                }
                mutableStateOf(cached)
            },
        )
    }

    LaunchedEffect(videoUri, msPerThumb, thumbCount, tileWidthPx, tileHeightPx) {
        if (videoUri == null || thumbCount <= 0 || tileWidthPx <= 0 || tileHeightPx <= 0) {
            return@LaunchedEffect
        }

        val requests = Channel<Int>(Channel.UNLIMITED)
        // Shared with the workers, which drop indices that scrolled away before their turn.
        val queued: MutableSet<Int> = ConcurrentHashMap.newKeySet()

        coroutineScope {
            launch {
                snapshotFlow { wantedRange(visibleRange(), thumbCount) }
                    .conflate()
                    .collect { wanted ->
                        if (wanted.isEmpty()) return@collect
                        // Nearest the viewport centre first: that is what the user sees.
                        val center = (wanted.first + wanted.last) / 2
                        wanted.sortedBy { abs(it - center) }.forEach { index ->
                            if (frames.isLoaded(index)) return@forEach
                            if (!queued.add(index)) return@forEach
                            requests.send(index)
                        }
                    }
            }

            repeat(decodeParallelism()) {
                launch(Dispatchers.IO) {
                    decodeWorker(
                        context = context,
                        videoUri = videoUri,
                        requests = requests,
                        queued = queued,
                        frames = frames,
                        thumbCount = thumbCount,
                        msPerThumb = msPerThumb,
                        durationMs = durationMs,
                        tileWidthPx = tileWidthPx,
                        tileHeightPx = tileHeightPx,
                        visibleRange = visibleRange,
                    )
                }
            }
        }
    }

    return frames
}

/**
 * Pulls indices off [requests] until cancelled, decoding each into [frames].
 * Requests that are no longer near the viewport are dropped rather than decoded, so a fast
 * scroll doesn't leave the pool working through a backlog of tiles nobody is looking at.
 */
private suspend fun decodeWorker(
    context: Context,
    videoUri: Uri,
    requests: Channel<Int>,
    queued: MutableSet<Int>,
    frames: FilmstripFrames,
    thumbCount: Int,
    msPerThumb: Long,
    durationMs: Long,
    tileWidthPx: Int,
    tileHeightPx: Int,
    visibleRange: () -> IntRange,
) {
    val retriever = MediaMetadataRetriever()
    try {
        retriever.setDataSource(context, videoUri)
        val (dstWidth, dstHeight) = retriever.coverSize(tileWidthPx, tileHeightPx)

        for (index in requests) {
            // Either already decoded, or scrolled out of relevance while queued. Forgetting
            // it lets the producer ask again if it comes back into view.
            if (frames.isLoaded(index) || index !in wantedRange(visibleRange(), thumbCount)) {
                queued.remove(index)
                continue
            }

            val timeUs = (index.toLong() * msPerThumb)
                .coerceIn(0L, (durationMs - 1).coerceAtLeast(0L)) * 1_000L
            val bitmap = retriever.scaledFrame(timeUs, dstWidth, dstHeight)
                ?.centerCropTo(tileWidthPx, tileHeightPx)

            if (bitmap == null) {
                queued.remove(index)
                continue
            }

            val image = bitmap.asImageBitmap()
            frameCache.put(cacheKey(videoUri, msPerThumb, tileWidthPx, index), image)
            // Snapshot state is thread-safe; Compose picks this up without a main-thread hop.
            frames.put(index, image)
        }
    } catch (_: Throwable) {
        // Unreadable or unsupported media: the strip simply stays empty.
    } finally {
        runCatching { retriever.release() }
    }
}

/** Retrievers are memory hungry, so the pool stays small regardless of core count. */
private fun decodeParallelism(): Int =
    min(3, Runtime.getRuntime().availableProcessors()).coerceAtLeast(1)

private fun wantedRange(visible: IntRange, thumbCount: Int): IntRange {
    if (visible.isEmpty() || thumbCount <= 0) return IntRange.EMPTY
    val first = (visible.first - PrefetchMargin).coerceIn(0, thumbCount - 1)
    val last = (visible.last + PrefetchMargin).coerceIn(0, thumbCount - 1)
    return first..last
}

/**
 * Smallest decode size that still covers a [tileWidthPx] x [tileHeightPx] tile, based on
 * the video's real (rotation-corrected) dimensions. Decoding at "cover" size means
 * ContentScale.Crop never has to upscale, and no frame holds more pixels than it draws.
 */
private fun MediaMetadataRetriever.coverSize(tileWidthPx: Int, tileHeightPx: Int): Pair<Int, Int> {
    val rawWidth = extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()
    val rawHeight = extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()
    val rotation = extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0

    // A rotated track reports its pre-rotation dimensions.
    val swap = rotation == 90 || rotation == 270
    val width = if (swap) rawHeight else rawWidth
    val height = if (swap) rawWidth else rawHeight

    if (width == null || height == null || width <= 0 || height <= 0) {
        return tileWidthPx to tileHeightPx
    }

    val videoAspect = width.toFloat() / height
    val tileAspect = tileWidthPx.toFloat() / tileHeightPx
    return if (videoAspect > tileAspect) {
        (tileHeightPx * videoAspect).roundToInt().coerceAtLeast(1) to tileHeightPx
    } else {
        tileWidthPx to (tileWidthPx / videoAspect).roundToInt().coerceAtLeast(1)
    }
}

/**
 * Trims a cover-scaled frame down to exactly the tile it will be drawn in. Without this
 * every frame would cache the pixels ContentScale.Crop throws away, and a long strip is
 * hundreds of frames.
 */
private fun Bitmap.centerCropTo(width: Int, height: Int): Bitmap {
    val cropWidth = width.coerceAtMost(this.width)
    val cropHeight = height.coerceAtMost(this.height)
    if (cropWidth == this.width && cropHeight == this.height) return this

    val x = (this.width - cropWidth) / 2
    val y = (this.height - cropHeight) / 2
    val cropped = Bitmap.createBitmap(this, x, y, cropWidth, cropHeight)
    // createBitmap can hand back the original when the region covers it entirely.
    if (cropped !== this) recycle()
    return cropped
}

/**
 * OPTION_CLOSEST_SYNC restricts seeking to keyframes, which is dramatically cheaper than
 * an exact seek and indistinguishable at filmstrip size.
 */
private fun MediaMetadataRetriever.scaledFrame(timeUs: Long, width: Int, height: Int): Bitmap? =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
        getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, width, height)
    } else {
        getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let { full ->
            val scaled = Bitmap.createScaledBitmap(full, width, height, true)
            if (scaled !== full) full.recycle()
            scaled
        }
    }
