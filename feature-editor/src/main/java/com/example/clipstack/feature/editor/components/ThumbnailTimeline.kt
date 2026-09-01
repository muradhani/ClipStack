package com.example.clipstack.feature.editor.components

import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.clipstack.common.ui.theme.Amber
import com.example.clipstack.common.ui.theme.ClipStackColors
import com.example.clipstack.common.ui.theme.Green
import com.example.clipstack.common.ui.theme.Violet
import com.example.clipstack.feature.editor.EditorIntent
import com.example.clipstack.feature.editor.EditorUiState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.filterNotNull
import kotlin.math.abs
import kotlin.math.roundToInt

private val ThumbWidth = 44.dp
private val StripHeight = 56.dp
private val TrackHeight = 26.dp
private val PlayheadWidth = 3.dp

/** Upper bound on generated frames so long videos don't spawn thousands of decodes. */
private const val MaxThumbs = 240

/** Minimum gap between scrub seeks; each one costs a decoder seek plus a re-render. */
private const val ScrubIntervalMs = 40L

/** Above this gap a position report is a seek or a loop, not drift, so the strip jumps. */
private const val ResyncToleranceMs = 400.0

/** Share of the remaining error absorbed per frame; locks onto the report in ~0.3s. */
private const val ResyncEasing = 0.05

/**
 * Scroll-to-seek filmstrip. The playhead is pinned to the horizontal centre and the
 * timeline content slides underneath it, so dragging the strip scrubs the video and
 * playback scrolls the strip back.
 */
@Composable
fun ThumbnailTimeline(
    state: EditorUiState,
    videoUri: Uri?,
    colors: ClipStackColors,
    onIntent: (EditorIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val durationMs = state.durationMs.coerceAtLeast(1L)
    val density = LocalDensity.current

    // Round-trip through integer pixels so item widths match the scroll maths exactly.
    val thumbWidthPx = with(density) { ThumbWidth.roundToPx() }
    val thumbWidthDp = with(density) { thumbWidthPx.toDp() }

    val msPerThumb = remember(durationMs) { pickThumbInterval(durationMs) }
    val thumbCount = remember(durationMs, msPerThumb) {
        ((durationMs + msPerThumb - 1) / msPerThumb).toInt().coerceAtLeast(1)
    }
    val pxPerMs = thumbWidthPx.toFloat() / msPerThumb.toFloat()

    val lazyState = rememberLazyListState()
    val latestState by rememberUpdatedState(state)
    val currentOnIntent by rememberUpdatedState(onIntent)

    // Pixels scrolled past the content start; equals playhead time * pxPerMs.
    // Read lazily (never during composition) so scrolling only redraws, never recomposes.
    val scrollPxState = remember(thumbWidthPx) {
        derivedStateOf {
            (lazyState.firstVisibleItemIndex.toLong() * thumbWidthPx +
                lazyState.firstVisibleItemScrollOffset).toFloat()
        }
    }
    val scrollPx: () -> Float = { scrollPxState.value }

    // Remembered so FilmStrip stays skippable: an unstable lambda parameter would force
    // the LazyRow to recompose on every scrub update.
    val visibleRange: () -> IntRange = remember(lazyState) {
        {
            val info = lazyState.layoutInfo.visibleItemsInfo
            if (info.isEmpty()) IntRange.EMPTY else info.first().index..info.last().index
        }
    }

    var userScrubbing by remember { mutableStateOf(false) }

    fun fractionAt(px: Float) = (px / pxPerMs / durationMs).coerceIn(0f, 1f)

    // A drag on the strip opens a scrub session.
    LaunchedEffect(lazyState, pxPerMs, durationMs) {
        lazyState.interactionSource.interactions.collect { interaction ->
            if (interaction is DragInteraction.Start) {
                userScrubbing = true
                currentOnIntent(EditorIntent.ScrubStart(fractionAt(scrollPx()), isRelative = false))
            }
        }
    }

    // Scroll offset drives the seek while the session is open. Each update makes the
    // engine seek and re-render, which is far too expensive to run once per scrolled
    // pixel, so updates are conflated and rate limited; the strip itself still scrolls
    // at full frame rate because that is driven by the list, not by this state.
    LaunchedEffect(lazyState, pxPerMs, durationMs) {
        snapshotFlow { if (userScrubbing) scrollPx() else null }
            .filterNotNull()
            .conflate()
            .collect { px ->
                currentOnIntent(EditorIntent.ScrubUpdate(fractionAt(px), isRelative = false))
                delay(ScrubIntervalMs)
            }
    }

    // The session closes once the drag and its fling have both settled.
    LaunchedEffect(lazyState, pxPerMs, durationMs) {
        snapshotFlow { lazyState.isScrollInProgress }.collect { scrolling ->
            if (!scrolling && userScrubbing) {
                userScrubbing = false
                // Land exactly where the strip settled: rate limiting may have skipped it.
                currentOnIntent(EditorIntent.ScrubUpdate(fractionAt(scrollPx()), isRelative = false))
                currentOnIntent(EditorIntent.ScrubEnd)
            }
        }
    }

    // Playback (and any external seek) scrolls the strip back under the playhead.
    // Only while paused: during playback the frame-clock loop below owns the scroll.
    LaunchedEffect(lazyState, pxPerMs, thumbWidthPx, thumbCount) {
        snapshotFlow {
            if (userScrubbing || latestState.isPlaying) null else latestState.currentTimeMs
        }
            .filterNotNull()
            .collect { timeMs ->
                val targetPx = timeMs.coerceAtLeast(0L) * pxPerMs
                if (abs(targetPx - scrollPx()) < 1f) return@collect
                val index = (targetPx / thumbWidthPx).toInt().coerceIn(0, thumbCount - 1)
                val offset = (targetPx - index.toLong() * thumbWidthPx).roundToInt()
                lazyState.scrollToItem(index, offset.coerceAtLeast(0))
            }
    }

    // The engine only reports its position about 20 times a second, so scrolling straight
    // to each report makes the strip visibly step. Instead the position is advanced from
    // the frame clock and the strip is scrolled by the per-frame delta, easing towards
    // each report rather than snapping to it. A gap too large to be drift -- a seek, or a
    // trim loop wrapping back to the start -- re-anchors instead.
    LaunchedEffect(lazyState, pxPerMs, durationMs) {
        snapshotFlow { latestState.isPlaying && !userScrubbing }
            .collectLatest { following ->
                if (!following) return@collectLatest

                var clockMs = latestState.currentTimeMs.toDouble()
                var lastFrameNanos = withFrameNanos { it }

                while (true) {
                    val frameNanos = withFrameNanos { it }
                    clockMs += (frameNanos - lastFrameNanos) / 1_000_000.0
                    lastFrameNanos = frameNanos

                    val reportedMs = latestState.currentTimeMs.toDouble()
                    clockMs = if (abs(reportedMs - clockMs) > ResyncToleranceMs) {
                        reportedMs
                    } else {
                        clockMs + (reportedMs - clockMs) * ResyncEasing
                    }

                    val targetPx = (clockMs * pxPerMs).coerceIn(0.0, durationMs * pxPerMs.toDouble())
                    val delta = (targetPx - scrollPx()).toFloat()
                    if (delta != 0f) lazyState.scrollBy(delta)
                }
            }
    }

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val halfViewportPx = with(density) { (maxWidth / 2).roundToPx() }
        val halfViewportDp = with(density) { halfViewportPx.toDp() }
        val centerPx = halfViewportPx.toFloat()

        // Maps a timestamp to its x position. Called from draw lambdas only, so that
        // scrolling invalidates the drawing without recomposing the timeline.
        val xForMs: (Long) -> Float = remember(centerPx, pxPerMs, scrollPxState) {
            { ms -> centerPx - scrollPxState.value + ms * pxPerMs }
        }

        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = formatTime(state.currentTimeMs),
                    color = colors.tx,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                )
                Text(
                    text = formatTime(state.durationMs),
                    color = colors.tx,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                )
            }

            Spacer(Modifier.height(8.dp))

            FilmStrip(
                lazyState = lazyState,
                videoUri = videoUri,
                thumbCount = thumbCount,
                thumbWidthDp = thumbWidthDp,
                thumbWidthPx = thumbWidthPx,
                msPerThumb = msPerThumb,
                durationMs = durationMs,
                visibleRange = visibleRange,
                contentPadding = halfViewportDp,
                centerPx = centerPx,
                trimStartMs = state.trimStartMs,
                trimEndMs = state.trimEndMs,
                xForMs = xForMs,
            )

            Spacer(Modifier.height(10.dp))

            TransportRow(
                isPlaying = state.isPlaying,
                colors = colors,
                centerPx = centerPx,
                onIntent = onIntent,
            )

            Spacer(Modifier.height(10.dp))

            TrackBars(
                state = state,
                centerPx = centerPx,
                xForMs = xForMs,
            )
        }
    }
}

@Composable
private fun FilmStrip(
    lazyState: androidx.compose.foundation.lazy.LazyListState,
    videoUri: Uri?,
    thumbCount: Int,
    thumbWidthDp: Dp,
    thumbWidthPx: Int,
    msPerThumb: Long,
    durationMs: Long,
    visibleRange: () -> IntRange,
    contentPadding: Dp,
    centerPx: Float,
    trimStartMs: Long,
    trimEndMs: Long,
    xForMs: (Long) -> Float,
) {
    val stripHeightPx = with(LocalDensity.current) { StripHeight.roundToPx() }

    val frames = rememberFilmstripFrames(
        videoUri = videoUri,
        thumbCount = thumbCount,
        msPerThumb = msPerThumb,
        durationMs = durationMs,
        tileWidthPx = thumbWidthPx,
        tileHeightPx = stripHeightPx,
        visibleRange = visibleRange,
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(StripHeight),
    ) {
        LazyRow(
            state = lazyState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = contentPadding),
        ) {
            items(thumbCount, key = { it }) { index ->
                val frame = frames[index]
                Box(
                    modifier = Modifier
                        .width(thumbWidthDp)
                        .height(StripHeight),
                ) {
                    if (frame != null) {
                        Image(
                            bitmap = frame,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            filterQuality = FilterQuality.Low,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }

        Canvas(modifier = Modifier.fillMaxSize()) {
            // Positions are resolved here rather than in composition so that scrolling
            // only triggers a redraw.
            val trimStartX = xForMs(trimStartMs)
            val trimEndX = xForMs(trimEndMs)

            // Dim whatever the current trim excludes.
            if (trimStartX > 0f) {
                drawRect(
                    color = Color.Black.copy(alpha = 0.55f),
                    size = size.copy(width = trimStartX.coerceAtMost(size.width)),
                )
            }
            if (trimEndX < size.width) {
                val left = trimEndX.coerceAtLeast(0f)
                drawRect(
                    color = Color.Black.copy(alpha = 0.55f),
                    topLeft = Offset(left, 0f),
                    size = size.copy(width = size.width - left),
                )
            }
            drawPlayhead(centerPx, size.height)
        }
    }
}

@Composable
private fun TransportRow(
    isPlaying: Boolean,
    colors: ClipStackColors,
    centerPx: Float,
    onIntent: (EditorIntent) -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp),
        contentAlignment = Alignment.Center,
    ) {
        // Drawn first so the buttons sit on top of the playhead, as in the design.
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawPlayhead(centerPx, size.height)
        }

        Row(
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircleButton(
                size = 40.dp,
                color = Color.Transparent,
                onClick = { onIntent(EditorIntent.SkipBack) },
            ) {
                Icon(
                    Icons.Default.SkipPrevious,
                    "Rewind",
                    tint = colors.mu,
                    modifier = Modifier.size(22.dp),
                )
            }

            Spacer(Modifier.width(28.dp))

            CircleButton(
                size = 52.dp,
                color = Violet,
                onClick = { onIntent(EditorIntent.TogglePlayPause) },
            ) {
                Icon(
                    if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    if (isPlaying) "Pause" else "Play",
                    tint = Color.White,
                    modifier = Modifier.size(24.dp),
                )
            }

            Spacer(Modifier.width(28.dp))

            CircleButton(
                size = 40.dp,
                color = Color.Transparent,
                onClick = { onIntent(EditorIntent.SkipForward) },
            ) {
                Icon(
                    Icons.Default.SkipNext,
                    "Forward",
                    tint = colors.mu,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }
}

@Composable
private fun TrackBars(
    state: EditorUiState,
    centerPx: Float,
    xForMs: (Long) -> Float,
) {
    val bars = buildList {
        add(Violet to (state.trimStartMs to state.trimEndMs))
        if (state.hasGameplay) {
            add(
                Green to (
                    (state.gameStart * state.durationMs).toLong() to
                        (state.gameEnd * state.durationMs).toLong()
                    )
            )
        }
        if (state.hasSubs) {
            add(
                Amber to (
                    (state.subStart * state.durationMs).toLong() to
                        (state.subEnd * state.durationMs).toLong()
                    )
            )
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        bars.forEach { (color, range) ->
            val (startMs, endMs) = range
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(TrackHeight),
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val left = xForMs(startMs)
                    val right = xForMs(endMs)
                    val width = (right - left).coerceAtLeast(2f)
                    drawRoundRect(
                        color = color,
                        topLeft = Offset(left, 0f),
                        size = Size(width, size.height),
                        cornerRadius = CornerRadius(6.dp.toPx()),
                    )
                    drawPlayhead(centerPx, size.height)
                }
            }
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawPlayhead(
    centerPx: Float,
    height: Float,
) {
    drawLine(
        color = Color.White,
        start = Offset(centerPx, 0f),
        end = Offset(centerPx, height),
        strokeWidth = PlayheadWidth.toPx(),
        cap = StrokeCap.Round,
    )
}

/** Picks a frame interval that keeps the strip under [MaxThumbs] images. */
private fun pickThumbInterval(durationMs: Long): Long {
    val steps = longArrayOf(250, 500, 1_000, 2_000, 5_000, 10_000, 15_000, 30_000, 60_000)
    steps.forEach { step -> if (durationMs / step <= MaxThumbs) return step }
    return (durationMs / MaxThumbs).coerceAtLeast(60_000)
}
