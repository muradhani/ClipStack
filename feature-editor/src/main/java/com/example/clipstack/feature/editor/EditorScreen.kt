package com.example.clipstack.feature.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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

@Composable
fun EditorScreen(
    videoEngine: VideoEngine,
    onBack: () -> Unit,
    onExport: () -> Unit,
    onLayout: () -> Unit,
    onGameplay: () -> Unit,
    onSubtitles: () -> Unit,
) {
    val colors = LocalClipStackColors.current
    val editorBg = if (colors.isDark) Color(0xFF08080E) else Color(0xFFEAEAF4)

    var isPlaying by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var currentTimeMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var isSeeking by remember { mutableStateOf(false) }

    // Poll playback position
    LaunchedEffect(Unit) {
        while (isActive) {
            if (!isSeeking) {
                val dur = videoEngine.getDurationMs()
                if (dur > 0) {
                    durationMs = dur
                    currentTimeMs = videoEngine.getCurrentPositionMs()
                    progress = currentTimeMs.toFloat() / dur.toFloat()
                }
            }
            // Sync playing state
            isPlaying = videoEngine.isPlaying()
            delay(200)
        }
    }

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
                text = "Project.mp4",
                modifier = Modifier.weight(1f),
                color = colors.tx,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            CircleButton(size = 32.dp, color = colors.s2, onClick = {}) {
                Icon(Icons.Default.Undo, "Undo", tint = colors.mu, modifier = Modifier.size(14.dp))
            }
            CircleButton(size = 32.dp, color = colors.s2, onClick = {}) {
                Icon(Icons.Default.Redo, "Redo", tint = colors.mu, modifier = Modifier.size(14.dp))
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
                    .aspectRatio(9f / 16f)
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
                    text = formatTime(currentTimeMs),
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
                        .height(20.dp)
                        .pointerInput(durationMs) {
                            detectTapGestures { offset ->
                                val newProg = (offset.x / size.width).coerceIn(0f, 1f)
                                progress = newProg
                                currentTimeMs = (newProg * durationMs).toLong()
                                videoEngine.seekTo(currentTimeMs)
                            }
                        }
                        .pointerInput(durationMs) {
                            detectHorizontalDragGestures(
                                onDragStart = { isSeeking = true },
                                onDragEnd = {
                                    videoEngine.seekTo((progress * durationMs).toLong())
                                    isSeeking = false
                                },
                                onHorizontalDrag = { change, _ ->
                                    val newProg =
                                        (change.position.x / size.width).coerceIn(0f, 1f)
                                    progress = newProg
                                    currentTimeMs = (newProg * durationMs).toLong()
                                },
                            )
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
                    text = formatTime(durationMs),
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
                    videoEngine.seekTo(newPos)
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
                    videoEngine.seekTo(newPos)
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
                        TimelineTrack("MAIN VIDEO", "Morning Vlog.mp4", Violet, 0.02f, 0.88f)
                        TimelineTrack("GAMEPLAY", "Gameplay clip", Green, 0.02f, 0.68f)
                        TimelineTrack("SUBTITLES", "Subscribe!", Amber, 0.20f, 0.55f)
                    }

                    // Playhead overlay — matchParentSize so it doesn't expand the Box
                    BoxWithConstraints(modifier = Modifier.matchParentSize()) {
                        val playheadX = maxWidth * clampedProg
                        Box(
                            modifier = Modifier
                                .offset(x = playheadX - 1.dp)
                                .width(2.dp)
                                .fillMaxHeight()
                                .background(Cyan.copy(alpha = 0.9f)),
                        )
                        Box(
                            modifier = Modifier
                                .offset(x = playheadX - 5.dp, y = (-4).dp)
                                .size(10.dp)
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
                    ToolItem(Icons.Default.MusicNote, "Audio", colors.mu, onClick = {})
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
    widthFraction: Float,
) {
    val colors = LocalClipStackColors.current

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
                .height(28.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(color.copy(alpha = 0.10f)),
        ) {
            val barWidth = maxWidth * widthFraction
            val barOffset = maxWidth * startFraction

            Box(
                modifier = Modifier
                    .offset(x = barOffset)
                    .width(barWidth)
                    .fillMaxHeight()
                    .padding(vertical = 3.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(color),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    text = clipName,
                    modifier = Modifier.padding(horizontal = 8.dp),
                    color = Color.White,
                    fontSize = 8.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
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

private fun formatTime(ms: Long): String {
    val totalSeconds = (ms / 1000).toInt().coerceAtLeast(0)
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return "$minutes:${seconds.toString().padStart(2, '0')}"
}
