package com.example.clipstack.feature.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Redo
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.clipstack.common.ui.GLView
import com.example.clipstack.common.ui.theme.Amber
import com.example.clipstack.common.ui.theme.Cyan
import com.example.clipstack.common.ui.theme.Green
import com.example.clipstack.common.ui.theme.LocalClipStackColors
import com.example.clipstack.common.ui.theme.Violet
import com.example.clipstack.core.renderer.VideoEngine
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

// Snapshot for undo/redo
private data class EditorSnapshot(
    val mainStart: Float, val mainEnd: Float,
    val gameStart: Float, val gameEnd: Float,
    val subStart: Float, val subEnd: Float,
)

@Composable
fun EditorScreen(
    videoEngine: VideoEngine,
    onBack: () -> Unit,
    onExport: () -> Unit,
    onLayout: () -> Unit,
    onGameplay: () -> Unit,
    onSubtitles: () -> Unit,
    onAudio: () -> Unit = {},
    onAspectRatio: () -> Unit = {},
    previewAspectRatio: Float = 9f / 16f,
    projectTitle: String = "Project.mp4",
) {
    val colors = LocalClipStackColors.current
    val editorBg = if (colors.isDark) Color(0xFF08080E) else Color(0xFFEAEAF4)

    var isPlaying by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var currentTimeMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var isSeeking by remember { mutableStateOf(false) }

    // Track trim positions (fractions 0..1 of total duration)
    var mainStart by remember { mutableFloatStateOf(0.00f) }
    var mainEnd by remember { mutableFloatStateOf(1.00f) }
    var gameStart by remember { mutableFloatStateOf(0.00f) }
    var gameEnd by remember { mutableFloatStateOf(1.00f) }
    var subStart by remember { mutableFloatStateOf(0.00f) }
    var subEnd by remember { mutableFloatStateOf(1.00f) }

    // Track existence (polled from engine)
    var hasGameplay by remember { mutableStateOf(false) }
    var hasSubs by remember { mutableStateOf(false) }

    // Undo/redo stacks
    val undoStack = remember { mutableStateListOf<EditorSnapshot>() }
    val redoStack = remember { mutableStateListOf<EditorSnapshot>() }
    val canUndo = undoStack.isNotEmpty()
    val canRedo = redoStack.isNotEmpty()

    fun saveSnapshot() {
        undoStack.add(EditorSnapshot(mainStart, mainEnd, gameStart, gameEnd, subStart, subEnd))
        redoStack.clear()
    }

    fun undo() {
        if (undoStack.isEmpty()) return
        redoStack.add(EditorSnapshot(mainStart, mainEnd, gameStart, gameEnd, subStart, subEnd))
        val snap = undoStack.removeLast()
        mainStart = snap.mainStart; mainEnd = snap.mainEnd
        gameStart = snap.gameStart; gameEnd = snap.gameEnd
        subStart = snap.subStart; subEnd = snap.subEnd
        videoEngine.setMainTrimFraction(mainStart, mainEnd)
        val seekPos = (mainStart * durationMs).toLong()
        videoEngine.seekTo(seekPos)
        progress = if (durationMs > 0) seekPos.toFloat() / durationMs else 0f
        currentTimeMs = seekPos
    }

    fun redo() {
        if (redoStack.isEmpty()) return
        undoStack.add(EditorSnapshot(mainStart, mainEnd, gameStart, gameEnd, subStart, subEnd))
        val snap = redoStack.removeLast()
        mainStart = snap.mainStart; mainEnd = snap.mainEnd
        gameStart = snap.gameStart; gameEnd = snap.gameEnd
        subStart = snap.subStart; subEnd = snap.subEnd
        videoEngine.setMainTrimFraction(mainStart, mainEnd)
        val seekPos = (mainStart * durationMs).toLong()
        videoEngine.seekTo(seekPos)
        progress = if (durationMs > 0) seekPos.toFloat() / durationMs else 0f
        currentTimeMs = seekPos
    }

    // Stop audio & reset when leaving the editor screen
    DisposableEffect(videoEngine) {
        onDispose {
            videoEngine.pause()
            videoEngine.seekTo(0)
        }
    }

    // Poll playback position (~30fps) for smooth cursor
    LaunchedEffect(Unit) {
        var frameCount = 0
        while (isActive) {
            if (!isSeeking) {
                val dur = videoEngine.getDurationMs()
                if (dur > 0) {
                    durationMs = dur
                    currentTimeMs = videoEngine.getCurrentPositionMs()
                    progress = currentTimeMs.toFloat() / dur.toFloat()
                }
                isPlaying = videoEngine.isPlaying()
            }
            // Check track presence less often (every 30 polls)
            if (++frameCount % 30 == 0) {
                hasGameplay = videoEngine.hasGameplayVideo()
                hasSubs = videoEngine.hasSubtitles()
            }
            delay(33) // ~30fps polling — smooth enough for cursor, minimal overhead
        }
    }

    // Trimmed time helpers
    val trimStartMs = (mainStart * durationMs).toLong()
    val trimEndMs = (mainEnd * durationMs).toLong()
    val trimDurationMs = (trimEndMs - trimStartMs).coerceAtLeast(1L)
    val posInTrimMs = (currentTimeMs - trimStartMs).coerceIn(0L, trimDurationMs)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(editorBg)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // ─── Top Bar ─────────────────────────────────────────────────
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CircleButton(
                size = 32.dp,
                color = colors.s2,
                onClick = onBack,
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = colors.tx, modifier = Modifier.size(18.dp))
            }

            Text(
                text = projectTitle,
                modifier = Modifier.weight(1f),
                color = colors.tx,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            CircleButton(size = 32.dp, color = colors.s2, onClick = { undo() }) {
                Icon(Icons.Default.Undo, "Undo", tint = if (canUndo) colors.tx else colors.mu, modifier = Modifier.size(14.dp))
            }
            CircleButton(size = 32.dp, color = colors.s2, onClick = { redo() }) {
                Icon(Icons.Default.Redo, "Redo", tint = if (canRedo) colors.tx else colors.mu, modifier = Modifier.size(14.dp))
            }

            Surface(
                shape = RoundedCornerShape(50),
                color = Violet,
                onClick = onExport,
            ) {
                Text(
                    text = "Save",
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.sp,
                )
            }
        }

        // ─── 9:16 Preview (fills remaining space) ────────────────────
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .aspectRatio(previewAspectRatio)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color.Black),
            ) {
                GLView(
                    engine = videoEngine,
                    modifier = Modifier.fillMaxSize(),
                )

                // Play/pause overlay
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable {
                            if (isPlaying) videoEngine.pause() else videoEngine.play()
                            isPlaying = !isPlaying
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    if (!isPlaying) {
                        Surface(
                            shape = CircleShape,
                            color = Color.Black.copy(alpha = 0.45f),
                        ) {
                            Box(
                                modifier = Modifier.size(48.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    Icons.Default.PlayArrow,
                                    "Play",
                                    tint = Color.White,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        // ─── Playback Controls ───────────────────────────────────────
        Column(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Progress row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = formatTime(posInTrimMs),
                    color = colors.mu,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Medium,
                )
                Spacer(Modifier.width(8.dp))

                // Interactive progress bar
                BoxWithConstraints(
                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp)
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                // Pause audio during scrub so it doesn't run ahead
                                val wasPlaying = isPlaying
                                if (wasPlaying) {
                                    videoEngine.pause()
                                    isPlaying = false
                                }
                                isSeeking = true
                                val w = size.width.toFloat().coerceAtLeast(1f)
                                progress = (down.position.x / w).coerceIn(0f, 1f)
                                currentTimeMs = (progress * durationMs).toLong()
                                videoEngine.seekTo(currentTimeMs)

                                try {
                                    drag(down.id) { change ->
                                        progress = (change.position.x / w).coerceIn(0f, 1f)
                                        currentTimeMs = (progress * durationMs).toLong()
                                        videoEngine.seekTo(currentTimeMs)
                                        change.consume()
                                    }
                                } finally {
                                    // Always runs — even if drag() is cancelled.
                                    // Keep isSeeking=true until after playFrom so
                                    // the polling loop doesn't overwrite the slider.
                                    val finalPos = currentTimeMs
                                    if (wasPlaying) {
                                        videoEngine.playFrom(finalPos)
                                        isPlaying = true
                                    } else {
                                        videoEngine.seekTo(finalPos)
                                    }
                                    isSeeking = false
                                }
                            }
                        },
                    contentAlignment = Alignment.CenterStart,
                ) {
                    val clampedProgress = progress.coerceIn(0f, 1f)
                    val thumbSize = 12.dp
                    val thumbOffset = (maxWidth - thumbSize) * clampedProgress

                    // Track background
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(50))
                            .background(colors.s3),
                    )
                    // Track fill
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(clampedProgress)
                            .height(4.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Violet),
                    )
                    // Thumb
                    Box(
                        modifier = Modifier
                            .offset(x = thumbOffset)
                            .size(thumbSize)
                            .clip(CircleShape)
                            .background(Violet)
                            .then(
                                Modifier.background(
                                    Color.White,
                                    CircleShape,
                                )
                            ),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(2.dp)
                                .clip(CircleShape)
                                .background(Violet),
                        )
                    }
                }

                Spacer(Modifier.width(8.dp))
                Text(
                    text = formatTime(trimDurationMs),
                    color = colors.mu,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Medium,
                )
            }

            // Transport row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircleButton(size = 36.dp, color = Color.Transparent, onClick = {
                    val newPos = (currentTimeMs - 5000).coerceAtLeast(0)
                    if (isPlaying) {
                        videoEngine.playFrom(newPos)
                    } else {
                        videoEngine.seekTo(newPos)
                    }
                }) {
                    Icon(Icons.Default.SkipPrevious, "Rewind", tint = colors.mu, modifier = Modifier.size(18.dp))
                }

                Spacer(Modifier.width(24.dp))

                CircleButton(
                    size = 40.dp,
                    color = Violet,
                    onClick = {
                        if (isPlaying) videoEngine.pause() else videoEngine.play()
                        isPlaying = !isPlaying
                    },
                ) {
                    Icon(
                        if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        if (isPlaying) "Pause" else "Play",
                        tint = Color.White,
                        modifier = Modifier.size(18.dp),
                    )
                }

                Spacer(Modifier.width(24.dp))

                CircleButton(size = 36.dp, color = Color.Transparent, onClick = {
                    val newPos = (currentTimeMs + 5000).coerceAtMost(durationMs)
                    if (isPlaying) {
                        videoEngine.playFrom(newPos)
                    } else {
                        videoEngine.seekTo(newPos)
                    }
                }) {
                    Icon(Icons.Default.SkipNext, "Forward", tint = colors.mu, modifier = Modifier.size(18.dp))
                }
            }
        }

        // ─── Timeline Card ───────────────────────────────────────────
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
            val clampedProg = progress.coerceIn(0f, 1f)
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = colors.s1,
                shadowElevation = if (colors.isDark) 0.dp else 2.dp,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    // Tracks (determine the height)
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        TimelineTrack("MAIN VIDEO", projectTitle, Violet,
                            startFraction = mainStart, endFraction = mainEnd,
                            durationMs = durationMs,
                            onStartChange = { mainStart = it },
                            onEndChange = { mainEnd = it },
                            onDragEnd = { start, end ->
                                saveSnapshot()
                                videoEngine.setMainTrimFraction(start, end)
                                val seekPos = (start * durationMs).toLong()
                                videoEngine.seekTo(seekPos)
                                progress = if (durationMs > 0) seekPos.toFloat() / durationMs else 0f
                                currentTimeMs = seekPos
                            },
                        )
                        if (hasGameplay) {
                            TimelineTrack("GAMEPLAY", "Gameplay overlay", Green,
                                startFraction = gameStart, endFraction = gameEnd,
                                durationMs = durationMs,
                                onStartChange = { gameStart = it },
                                onEndChange = { gameEnd = it },
                                onDragEnd = { start, _ ->
                                    saveSnapshot()
                                    val seekPos = (start * durationMs).toLong()
                                    videoEngine.seekTo(seekPos)
                                    progress = if (durationMs > 0) seekPos.toFloat() / durationMs else 0f
                                    currentTimeMs = seekPos
                                },
                            )
                        }
                        if (hasSubs) {
                            TimelineTrack("SUBTITLES", "Text overlay", Amber,
                                startFraction = subStart, endFraction = subEnd,
                                durationMs = durationMs,
                                onStartChange = { subStart = it },
                                onEndChange = { subEnd = it },
                                onDragEnd = { _, _ -> saveSnapshot() },
                            )
                        }
                    }

                    // Playhead overlay — aligned to the track bars (after 64dp label + 8dp gap)
                    BoxWithConstraints(modifier = Modifier.matchParentSize()) {
                        val trackStart = 72.dp // 64dp label + 8dp spacing
                        val trackWidth = maxWidth - trackStart
                        val playheadX = trackStart + trackWidth * clampedProg
                        Box(
                            modifier = Modifier
                                .offset(x = playheadX - 1.dp)
                                .width(2.dp)
                                .fillMaxHeight()
                                .background(Cyan.copy(alpha = 0.9f)),
                        )
                        // Diamond at the top of the tracks
                        Box(
                            modifier = Modifier
                                .offset(x = playheadX - 4.dp, y = (-2).dp)
                                .size(8.dp)
                                .rotate(45f)
                                .background(Cyan),
                        )
                    }
                }
            }
        }

        // ─── Bottom Toolbar ──────────────────────────────────────────
        Column(modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp, top = 8.dp)) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = colors.s1,
                shadowElevation = if (colors.isDark) 0.dp else 4.dp,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceAround,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ToolItem(Icons.Default.Layers, "Layout", colors.mu, onClick = onLayout)
                    ToolItem(Icons.Default.Videocam, "Gameplay", colors.mu, onClick = onGameplay)
                    ToolItem(Icons.Default.TextFields, "Subtitles", colors.mu, onClick = onSubtitles)
                    ToolItem(Icons.Default.MusicNote, "Audio", colors.mu, onClick = onAudio)
                    ToolItem(
                        Icons.Default.FileDownload, "Export",
                        tint = Color.White,
                        highlighted = true,
                        onClick = onExport,
                    )
                }
            }
        }
    }
}

// ─── Timeline Track ──────────────────────────────────────────────────────────

@Composable
private fun TimelineTrack(
    label: String,
    clipName: String,
    color: Color,
    startFraction: Float,
    endFraction: Float,
    durationMs: Long = 0L,
    onStartChange: (Float) -> Unit,
    onEndChange: (Float) -> Unit,
    onDragEnd: (start: Float, end: Float) -> Unit,
) {
    val colors = LocalClipStackColors.current
    val handleThreshold = 40f
    var isDragging by remember { mutableStateOf(false) }

    // Keep references stable so pointerInput(Unit) always sees the latest values
    val curStart by rememberUpdatedState(startFraction)
    val curEnd by rememberUpdatedState(endFraction)
    val curOnStart by rememberUpdatedState(onStartChange)
    val curOnEnd by rememberUpdatedState(onEndChange)
    val curOnDragEnd by rememberUpdatedState(onDragEnd)

    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = label,
                modifier = Modifier.width(64.dp),
                color = colors.mu,
                fontSize = 8.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Medium,
                letterSpacing = 0.5.sp,
                maxLines = 1,
            )

            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .height(32.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(color.copy(alpha = 0.10f))
                    .pointerInput(Unit) {
                        val trackW = size.width.toFloat()
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            isDragging = true
                            val touchX = down.position.x
                            val startPx = trackW * curStart
                            val endPx = trackW * curEnd

                            val distStart = kotlin.math.abs(touchX - startPx)
                            val distEnd = kotlin.math.abs(touchX - endPx)
                            val insideClip = touchX in startPx..endPx

                            val mode = when {
                                distStart < handleThreshold && distStart <= distEnd -> DragMode.START
                                distEnd < handleThreshold && distEnd < distStart -> DragMode.END
                                insideClip -> DragMode.MOVE
                                else -> null
                            }

                            if (mode != null) {
                                val clipWidth = curEnd - curStart
                                val touchOffset = touchX - startPx

                                drag(down.id) { change ->
                                    val frac = (change.position.x / trackW).coerceIn(0f, 1f)
                                    when (mode) {
                                        DragMode.START -> curOnStart(frac.coerceAtMost(curEnd - 0.03f))
                                        DragMode.END -> curOnEnd(frac.coerceAtLeast(curStart + 0.03f))
                                        DragMode.MOVE -> {
                                            val newStart = ((change.position.x - touchOffset) / trackW)
                                                .coerceIn(0f, 1f - clipWidth)
                                            curOnStart(newStart)
                                            curOnEnd(newStart + clipWidth)
                                        }
                                    }
                                    change.consume()
                                }
                                curOnDragEnd(curStart, curEnd)
                            }
                            isDragging = false
                        }
                    },
            ) {
                val clipStartDp = maxWidth * startFraction
                val clipWidthDp = maxWidth * (endFraction - startFraction)

                // Clip bar
                Box(
                    modifier = Modifier
                        .offset(x = clipStartDp)
                        .width(clipWidthDp.coerceAtLeast(8.dp))
                        .fillMaxHeight()
                        .padding(vertical = 2.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(color),
                ) {
                    // Clip name text
                    Text(
                        text = clipName,
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .padding(start = 14.dp, end = 14.dp),
                        color = Color.White,
                        fontSize = 8.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )

                    // Left handle grip
                    Column(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .padding(start = 3.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        repeat(3) {
                            Box(
                                modifier = Modifier
                                    .size(width = 2.dp, height = 6.dp)
                                    .clip(RoundedCornerShape(1.dp))
                                    .background(Color.White.copy(alpha = 0.55f)),
                            )
                        }
                    }

                    // Right handle grip
                    Column(
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .padding(end = 3.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        repeat(3) {
                            Box(
                                modifier = Modifier
                                    .size(width = 2.dp, height = 6.dp)
                                    .clip(RoundedCornerShape(1.dp))
                                    .background(Color.White.copy(alpha = 0.55f)),
                            )
                        }
                    }
                }
            }
        }

        // Time indicators (show start/end timestamps when trimmed or dragging)
        if (durationMs > 0 && (isDragging || startFraction > 0.01f || endFraction < 0.99f)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 72.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = formatTime((startFraction * durationMs).toLong()),
                    color = color.copy(alpha = 0.8f),
                    fontSize = 8.sp,
                    fontFamily = FontFamily.Monospace,
                )
                Text(
                    text = formatTime((endFraction * durationMs).toLong()),
                    color = color.copy(alpha = 0.8f),
                    fontSize = 8.sp,
                    fontFamily = FontFamily.Monospace,
                )
            }
        }
    }
}

private enum class DragMode { START, END, MOVE }

// ─── Bottom Toolbar Item ─────────────────────────────────────────────────────

@Composable
private fun ToolItem(
    icon: ImageVector,
    label: String,
    tint: Color,
    highlighted: Boolean = false,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (highlighted) Violet else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Icon(icon, label, tint = tint, modifier = Modifier.size(20.dp))
        Text(
            text = label,
            color = tint,
            fontSize = 9.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
    }
}

// ─── Circle Button ───────────────────────────────────────────────────────────

@Composable
private fun CircleButton(
    size: Dp,
    color: Color,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    Surface(
        shape = CircleShape,
        color = color,
        onClick = onClick,
        modifier = Modifier.size(size),
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
            content()
        }
    }
}

// ─── Helpers ─────────────────────────────────────────────────────────────────

private fun formatTime(ms: Long): String {
    val totalSeconds = (ms / 1000).toInt().coerceAtLeast(0)
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return "$minutes:${seconds.toString().padStart(2, '0')}"
}
