package com.example.clipstack.feature.editor

import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.ContentCut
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
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.decode.VideoFrameDecoder
import coil.request.ImageRequest
import coil.request.videoFrameMillis
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.clipstack.common.ui.GLView
import com.example.clipstack.common.ui.theme.Amber
import com.example.clipstack.common.ui.theme.Cyan
import com.example.clipstack.common.ui.theme.Green
import com.example.clipstack.common.ui.theme.LocalClipStackColors
import com.example.clipstack.common.ui.theme.Violet
import com.example.clipstack.core.renderer.VideoEngine

@Composable
fun EditorScreen(
    videoEngine: VideoEngine,
    videoUri: Uri?,
    onBack: () -> Unit,
    onExport: () -> Unit,
    onLayout: () -> Unit,
    onGameplay: () -> Unit,
    onSubtitles: () -> Unit,
    onAudio: () -> Unit = {},
    onAspectRatio: () -> Unit = {},
    projectTitle: String = "Project.mp4",
    viewModel: EditorViewModel = viewModel(factory = EditorViewModel.factory(videoEngine)),
) {
    val state by viewModel.uiState.collectAsState()
    val onIntent = viewModel::onIntent

    // Lifecycle handling: pause engine when navigating away, resume when returning
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentIsPlaying by rememberUpdatedState(state.isPlaying)
    var wasPlayingBeforePause by remember { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    if (currentIsPlaying) {
                        wasPlayingBeforePause = true
                        videoEngine.pause()
                    }
                }
                Lifecycle.Event.ON_RESUME -> {
                    // Refresh state from engine
                    onIntent(EditorIntent.UpdateAspectRatio(0f, 0f))

                    if (wasPlayingBeforePause) {
                        videoEngine.play()
                        wasPlayingBeforePause = false
                    }
                }
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Refresh state when returning to screen (e.g. from Aspect Ratio or Trim screen)
    LaunchedEffect(Unit) {
        onIntent(EditorIntent.RefreshTrimState)
        onIntent(EditorIntent.UpdateAspectRatio(0f, 0f))
    }

    val colors = LocalClipStackColors.current
    val editorBg = if (colors.isDark) Color(0xFF08080E) else Color(0xFFEAEAF4)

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
                onClick = {
                    if (state.isTrimMode) {
                        onIntent(EditorIntent.SetTrimMode(false))
                    } else {
                        onBack()
                    }
                },
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = colors.tx, modifier = Modifier.size(18.dp))
            }

            Text(
                text = if (state.isTrimMode) "Trim Video" else projectTitle,
                modifier = Modifier.weight(1f),
                color = colors.tx,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            if (state.isTrimMode) {
                TextButton(
                    onClick = {
                        onIntent(EditorIntent.SetTrimMode(false))
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = colors.mu)
                ) {
                    Text("Cancel", fontWeight = FontWeight.Medium, fontSize = 12.sp)
                }

                TextButton(
                    onClick = {
                        onIntent(EditorIntent.ApplyTrim)
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = Violet)
                ) {
                    Text("Apply", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            } else {
                CircleButton(size = 32.dp, color = colors.s2, onClick = { onIntent(EditorIntent.Undo) }) {
                    Icon(Icons.Default.Undo, "Undo", tint = if (state.canUndo) colors.tx else colors.mu, modifier = Modifier.size(14.dp))
                }
                CircleButton(size = 32.dp, color = colors.s2, onClick = { onIntent(EditorIntent.Redo) }) {
                    Icon(Icons.Default.Redo, "Redo", tint = if (state.canRedo) colors.tx else colors.mu, modifier = Modifier.size(14.dp))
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
        }

        // ─── Aspect Ratio Preview (fills remaining space) ───────────────────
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
                    .aspectRatio(state.aspectRatio)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color.Black),
            ) {
                GLView(
                    engine = videoEngine,
                    modifier = Modifier.fillMaxSize(),
                )

                // Subtitle Bounding Box Overlay
                val subtitlePos = state.activeSubtitlePos
                val subtitleSize = state.activeSubtitleSize
                if (!state.isTrimMode && state.isTransformingSubtitle && subtitlePos != null && subtitleSize != null) {
                    androidx.compose.foundation.Canvas(modifier = Modifier.fillMaxSize()) {
                        val centerX = subtitlePos.x * size.width
                        val centerY = subtitlePos.y * size.height
                        
                        // Use actual dimensions from engine with zero extra padding
                        val rectWidth = subtitleSize.width * size.width
                        val rectHeight = subtitleSize.height * size.height
                        
                        drawRect(
                            color = Violet.copy(alpha = 0.6f),
                            topLeft = androidx.compose.ui.geometry.Offset(centerX - rectWidth/2, centerY - rectHeight/2),
                            size = androidx.compose.ui.geometry.Size(rectWidth, rectHeight),
                            style = androidx.compose.ui.graphics.drawscope.Stroke(
                                width = 2.dp.toPx(),
                                pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(10f, 10f), 0f)
                            )
                        )
                        
                        // Draw corner handles
                        val handleSize = 6.dp.toPx()
                        val corners = listOf(
                            androidx.compose.ui.geometry.Offset(centerX - rectWidth/2, centerY - rectHeight/2),
                            androidx.compose.ui.geometry.Offset(centerX + rectWidth/2, centerY - rectHeight/2),
                            androidx.compose.ui.geometry.Offset(centerX - rectWidth/2, centerY + rectHeight/2),
                            androidx.compose.ui.geometry.Offset(centerX + rectWidth/2, centerY + rectHeight/2)
                        )
                        
                        corners.forEach { corner ->
                            drawCircle(
                                color = Color.White,
                                radius = handleSize,
                                center = corner
                            )
                            drawCircle(
                                color = Violet,
                                radius = handleSize,
                                center = corner,
                                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.5.dp.toPx())
                            )
                        }
                    }
                }

                // Gesture overlay (Tap to play/pause, Drag/Pinch for Subtitles, Tap to Edit)
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(state.isTrimMode) {
                            if (state.isTrimMode) {
                                detectTapGestures(
                                    onTap = { onIntent(EditorIntent.TogglePlayPause) },
                                )
                                return@pointerInput
                            }
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val xFrac = down.position.x / size.width
                                val yFrac = down.position.y / size.height
                                
                                if (!state.isTrimMode && viewModel.hitTestSubtitle(xFrac, yFrac)) {
                                    // Potential Subtitle Interaction
                                    var hasMoved = false
                                    onIntent(EditorIntent.SubtitleTransformStart)
                                    
                                    try {
                                        do {
                                            val event = awaitPointerEvent()
                                            val zoom = event.calculateZoom()
                                            val pan = event.calculatePan()
                                            
                                            if (zoom != 1f || pan.x != 0f || pan.y != 0f) {
                                                hasMoved = true
                                                val deltaX = pan.x / size.width
                                                val deltaY = pan.y / size.height
                                                onIntent(EditorIntent.SubtitleTransform(deltaX, deltaY, zoom))
                                                event.changes.forEach { it.consume() }
                                            }
                                        } while (event.changes.any { it.pressed })
                                    } finally {
                                        onIntent(EditorIntent.SubtitleTransformEnd)
                                    }
                                    
                                    // If it was just a tap (no drag/zoom), open the editor
                                    if (!hasMoved) {
                                        onSubtitles()
                                    }
                                } else {
                                    // Normal screen interaction (Play/Pause)
                                    var isMoved = false
                                    do {
                                        val event = awaitPointerEvent()
                                        if (event.calculatePan() != androidx.compose.ui.geometry.Offset.Zero) isMoved = true
                                    } while (event.changes.any { it.pressed })
                                    
                                    if (!isMoved) {
                                        onIntent(EditorIntent.TogglePlayPause)
                                    }
                                }
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    if (!state.isPlaying) {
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

                // Floating Aspect Ratio Button
                if (!state.isTrimMode) {
                    Surface(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(12.dp),
                        shape = RoundedCornerShape(50),
                        color = Color.Black.copy(alpha = 0.5f),
                        onClick = onAspectRatio,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                Icons.Default.AspectRatio,
                                "Aspect Ratio",
                                tint = Color.White,
                                modifier = Modifier.size(14.dp)
                            )
                            val ratioLabel = when {
                                kotlin.math.abs(state.aspectRatio - 9f/16f) < 0.05f -> "9:16"
                                kotlin.math.abs(state.aspectRatio - 16f/9f) < 0.05f -> "16:9"
                                kotlin.math.abs(state.aspectRatio - 1f) < 0.05f -> "1:1"
                                kotlin.math.abs(state.aspectRatio - 4f/5f) < 0.05f -> "4:5"
                                kotlin.math.abs(state.aspectRatio - 21f/9f) < 0.05f -> "21:9"
                                kotlin.math.abs(state.aspectRatio - 4f/3f) < 0.05f -> "4:3"
                                else -> "Custom"
                            }
                            Text(
                                text = ratioLabel,
                                color = Color.White,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }

        // ─── Playback Controls or Precision Trim Controls ───────────────────
        if (state.isTrimMode) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                PrecisionButton(
                    label = "-1f",
                    icon = Icons.Default.Remove,
                    onClick = {
                        val newStart = (state.mainStart - 33f / state.durationMs.coerceAtLeast(1L)).coerceIn(0f, state.mainEnd - 0.05f)
                        onIntent(EditorIntent.UpdateTrimPreview(newStart, state.mainEnd, anchorToStart = true))
                    },
                    colors = colors
                )

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = formatTime(state.trimDurationMs),
                        color = colors.tx,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        fontFamily = FontFamily.Monospace
                    )
                    Text(
                        text = "Selected duration",
                        color = colors.mu,
                        fontSize = 11.sp
                    )
                    if (state.trimActiveHandleLabel != null) {
                        Text(
                            text = buildString {
                                append(state.trimActiveHandleLabel)
                                if (state.isTrimLooping) append(" • Looping")
                            },
                            color = Violet,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }

                PrecisionButton(
                    label = "+1f",
                    icon = Icons.Default.Add,
                    onClick = {
                        val newEnd = (state.mainEnd + 33f / state.durationMs.coerceAtLeast(1L)).coerceIn(state.mainStart + 0.05f, 1f)
                        onIntent(EditorIntent.UpdateTrimPreview(state.mainStart, newEnd, anchorToStart = false))
                    },
                    colors = colors
                )
            }
        } else {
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
                        text = formatTime(state.posInTrimMs),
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
                                    val w = size.width.toFloat().coerceAtLeast(1f)
                                    onIntent(EditorIntent.ScrubStart(down.position.x / w))

                                    try {
                                        drag(down.id) { change ->
                                            onIntent(EditorIntent.ScrubUpdate(change.position.x / w))
                                            change.consume()
                                        }
                                    } finally {
                                        onIntent(EditorIntent.ScrubEnd)
                                    }
                                }
                            },
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        val clampedProgress = state.progress.coerceIn(0f, 1f)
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
                        text = formatTime(state.trimDurationMs),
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
                    CircleButton(size = 36.dp, color = Color.Transparent, onClick = { onIntent(EditorIntent.SkipBack) }) {
                        Icon(Icons.Default.SkipPrevious, "Rewind", tint = colors.mu, modifier = Modifier.size(18.dp))
                    }

                    Spacer(Modifier.width(24.dp))

                    CircleButton(
                        size = 40.dp,
                        color = Violet,
                        onClick = { onIntent(EditorIntent.TogglePlayPause) },
                    ) {
                        Icon(
                            if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            if (state.isPlaying) "Pause" else "Play",
                            tint = Color.White,
                            modifier = Modifier.size(18.dp),
                        )
                    }

                    Spacer(Modifier.width(24.dp))

                    CircleButton(size = 36.dp, color = Color.Transparent, onClick = { onIntent(EditorIntent.SkipForward) }) {
                        Icon(Icons.Default.SkipNext, "Forward", tint = colors.mu, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }

        // ─── Timeline Card or Trimmer Bar ───────────────────────────
        if (state.isTrimMode) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                // Precision times
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = formatTimePrecision((state.mainStart * state.durationMs).toLong()),
                        color = colors.tx,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                    Text(
                        text = formatTimePrecision((state.mainEnd * state.durationMs).toLong()),
                        color = colors.tx,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                }

                Spacer(Modifier.height(4.dp))

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(60.dp)
                ) {
                    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                        val trackWidth = maxWidth
                        val trackWidthPx = with(androidx.compose.ui.platform.LocalDensity.current) { trackWidth.toPx() }

                        // Thumbnails background
                        if (videoUri != null) {
                            Row(modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp))) {
                                repeat(10) { index ->
                                    val frameMs = (state.durationMs * index / 10)
                                    AsyncImage(
                                        model = ImageRequest.Builder(LocalContext.current)
                                            .data(videoUri)
                                            .decoderFactory(VideoFrameDecoder.Factory())
                                            .videoFrameMillis(frameMs)
                                            .crossfade(true)
                                            .build(),
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.weight(1f).fillMaxHeight()
                                    )
                                }
                            }
                        }

                        // Overlay for unselected regions
                        androidx.compose.foundation.Canvas(modifier = Modifier.fillMaxSize()) {
                            val startX = size.width * state.mainStart
                            val endX = size.width * state.mainEnd
                            val handleHalfWidth = 12.dp.toPx()
                            val selectionStartX = (startX + handleHalfWidth).coerceAtMost(endX)
                            val selectionEndX = (endX - handleHalfWidth).coerceAtLeast(startX)
                            val selectionWidth = (selectionEndX - selectionStartX).coerceAtLeast(0f)
                            
                            // Left dim
                            drawRect(
                                color = Color.Black.copy(alpha = 0.6f),
                                size = size.copy(width = startX)
                            )
                            // Right dim
                            drawRect(
                                color = Color.Black.copy(alpha = 0.6f),
                                topLeft = androidx.compose.ui.geometry.Offset(endX, 0f),
                                size = size.copy(width = size.width - endX)
                            )
                            
                            // Selection border
                            drawRect(
                                color = Violet,
                                topLeft = androidx.compose.ui.geometry.Offset(selectionStartX, 0f),
                                size = androidx.compose.ui.geometry.Size(selectionWidth, size.height),
                                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.dp.toPx())
                            )

                            // Playhead indicator
                            val playheadX = (state.currentTimeMs.toFloat() / state.durationMs.coerceAtLeast(1L).toFloat()) * size.width
                            if (playheadX in 0f..size.width) {
                                drawLine(
                                    color = Color.White,
                                    start = androidx.compose.ui.geometry.Offset(playheadX, 0f),
                                    end = androidx.compose.ui.geometry.Offset(playheadX, size.height),
                                    strokeWidth = 2.dp.toPx()
                                )
                            }
                        }

                        // Interactive handles
                        Box(modifier = Modifier.fillMaxSize()) {
                            // Start handle
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .width(24.dp)
                                    .offset(x = trackWidth * state.mainStart - 12.dp)
                                    .background(
                                        if (state.activeDragMode == com.example.clipstack.domain.editor.DragMode.START) Violet.copy(alpha = 0.85f) else Violet,
                                        RoundedCornerShape(topStart = 8.dp, bottomStart = 8.dp)
                                    )
                                    .pointerInput(Unit) {
                                        detectDragGestures(
                                            onDragStart = { 
                                                if (state.isPlaying) onIntent(EditorIntent.TogglePlayPause)
                                            },
                                            onDragEnd = { },
                                            onDragCancel = { }
                                        ) { change, dragAmount ->
                                            val delta = dragAmount.x / trackWidthPx
                                            val newStart = (state.mainStart + delta).coerceIn(0f, state.mainEnd - 0.05f)
                                            onIntent(EditorIntent.UpdateTrimPreview(newStart, state.mainEnd, anchorToStart = true))
                                            change.consume()
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Box(modifier = Modifier.width(3.dp).height(16.dp).background(Color.White.copy(alpha = 0.5f)))
                            }

                            // End handle
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .width(24.dp)
                                    .offset(x = trackWidth * state.mainEnd - 12.dp)
                                    .background(
                                        if (state.activeDragMode == com.example.clipstack.domain.editor.DragMode.END) Violet.copy(alpha = 0.85f) else Violet,
                                        RoundedCornerShape(topEnd = 8.dp, bottomEnd = 8.dp)
                                    )
                                    .pointerInput(Unit) {
                                        detectDragGestures(
                                            onDragStart = { 
                                                if (state.isPlaying) onIntent(EditorIntent.TogglePlayPause)
                                            },
                                            onDragEnd = { },
                                            onDragCancel = { }
                                        ) { change, dragAmount ->
                                            val delta = dragAmount.x / trackWidthPx
                                            val newEnd = (state.mainEnd + delta).coerceIn(state.mainStart + 0.05f, 1f)
                                            onIntent(EditorIntent.UpdateTrimPreview(state.mainStart, newEnd, anchorToStart = false))
                                            change.consume()
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Box(modifier = Modifier.width(3.dp).height(16.dp).background(Color.White.copy(alpha = 0.5f)))
                            }
                        }
                    }
                }
            }
        } else {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                val clampedProg = state.progress.coerceIn(0f, 1f)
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
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            TimelineTrack("MAIN VIDEO", projectTitle, Violet,
                                track = com.example.clipstack.domain.editor.TrackType.MAIN,
                                startFraction = state.mainStart, endFraction = state.mainEnd,
                                isDragging = false,
                                durationMs = state.durationMs,
                                isEditable = false,
                                onIntent = onIntent,
                            )
                            if (state.hasGameplay) {
                                TimelineTrack("GAMEPLAY", "Gameplay overlay", Green,
                                    track = com.example.clipstack.domain.editor.TrackType.GAME,
                                    startFraction = state.gameStart, endFraction = state.gameEnd,
                                    isDragging = false,
                                    durationMs = state.durationMs,
                                    isEditable = false,
                                    onIntent = onIntent,
                                )
                            }
                            if (state.hasSubs) {
                                TimelineTrack("SUBTITLES", "Text overlay", Amber,
                                    track = com.example.clipstack.domain.editor.TrackType.SUB,
                                    startFraction = state.subStart, endFraction = state.subEnd,
                                    isDragging = false,
                                    durationMs = state.durationMs,
                                    isEditable = false,
                                    onIntent = onIntent,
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
        }

        // ─── Bottom Toolbar ──────────────────────────────────────────
        if (!state.isTrimMode) {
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
                        ToolItem(
                            Icons.Default.ContentCut, 
                            "Trim", 
                            colors.mu, 
                            highlighted = state.isTrimMode,
                            onClick = { onIntent(EditorIntent.SetTrimMode(true)) }
                        )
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
        } else {
            // Extra bottom padding in trim mode to avoid nav bar overlap if navigationBarsPadding is not enough
            Spacer(Modifier.height(16.dp))
        }
    }
}

// ─── Timeline Track ──────────────────────────────────────────────────────────

@Composable
private fun TimelineTrack(
    label: String,
    clipName: String,
    color: Color,
    track: com.example.clipstack.domain.editor.TrackType,
    startFraction: Float,
    endFraction: Float,
    isDragging: Boolean,
    durationMs: Long = 0L,
    isEditable: Boolean = true,
    onIntent: (EditorIntent) -> Unit,
) {
    val colors = LocalClipStackColors.current
    val handleThresholdPx = 40f

    // Keep references stable so pointerInput(Unit) always sees the latest values
    val curTrack by rememberUpdatedState(track)
    val curOnIntent by rememberUpdatedState(onIntent)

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
                    .height(24.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(color.copy(alpha = 0.10f))
                    .pointerInput(Unit) {
                        val trackW = size.width.toFloat()
                        val thresholdFraction = handleThresholdPx / trackW

                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val touchFraction = (down.position.x / trackW).coerceIn(0f, 1f)

                            if (isEditable) {
                                curOnIntent(
                                    EditorIntent.TrackDragStart(curTrack, touchFraction, thresholdFraction)
                                )

                                drag(down.id) { change ->
                                    val frac = (change.position.x / trackW).coerceIn(0f, 1f)
                                    curOnIntent(EditorIntent.TrackDragUpdate(curTrack, frac))
                                    change.consume()
                                }

                                curOnIntent(EditorIntent.TrackDragEnd(curTrack))
                            } else {
                                // Not editable? Acts as a seeker
                                curOnIntent(EditorIntent.ScrubStart(touchFraction))
                                drag(down.id) { change ->
                                    val frac = (change.position.x / trackW).coerceIn(0f, 1f)
                                    curOnIntent(EditorIntent.ScrubUpdate(frac))
                                    change.consume()
                                }
                                curOnIntent(EditorIntent.ScrubEnd)
                            }
                        }
                    },
            ) {
                val clipStartDp = maxWidth * startFraction
                val clipWidthDp = maxWidth * (endFraction - startFraction)

                // Clip bar
                Box(
                    modifier = Modifier
                        .offset(x = clipStartDp)
                        .width(clipWidthDp.coerceAtLeast(4.dp))
                        .fillMaxHeight()
                        .padding(vertical = 2.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(color),
                ) {
                    // Clip name text
                    Text(
                        text = clipName,
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .padding(start = if (isEditable) 14.dp else 8.dp, end = 8.dp),
                        color = Color.White,
                        fontSize = 8.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )

                    if (isEditable) {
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

@Composable
private fun PrecisionButton(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    colors: com.example.clipstack.common.ui.theme.ClipStackColors
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = colors.s2,
        modifier = Modifier.height(40.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(icon, null, tint = colors.tx, modifier = Modifier.size(16.dp))
            Text(label, color = colors.tx, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
    }
}

private fun formatTime(ms: Long): String {
    val totalSeconds = (ms / 1000).toInt().coerceAtLeast(0)
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return "$minutes:${seconds.toString().padStart(2, '0')}"
}

private fun formatTimePrecision(ms: Long): String {
    val totalSeconds = (ms / 1000).toInt().coerceAtLeast(0)
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    val millis = (ms % 1000) / 10
    return "$minutes:${seconds.toString().padStart(2, '0')}.${millis.toString().padStart(2, '0')}"
}
