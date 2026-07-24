package com.example.clipstack.feature.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import com.example.clipstack.common.ui.GLView
import com.example.clipstack.common.ui.theme.Amber
import com.example.clipstack.common.ui.theme.Cyan
import com.example.clipstack.common.ui.theme.Green
import com.example.clipstack.common.ui.theme.LocalClipStackColors
import com.example.clipstack.common.ui.theme.Violet
import com.example.clipstack.common.ui.theme.VioletDark
import com.example.clipstack.core.renderer.VideoEngine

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
    val editorBackground = if (colors.isDark) Color(0xFF08080E) else Color(0xFFEAEAF4)
    var isPlaying by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(editorBackground)
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        EditorTopBar(
            textColor = colors.tx,
            mutedColor = colors.mu,
            onBack = onBack,
            onSave = onExport,
        )

        Spacer(modifier = Modifier.height(12.dp))

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentAlignment = Alignment.Center
        ) {
            val previewWidth = min(maxWidth * 0.84f, maxHeight * 9f / 16f)
            VideoPreview(
                videoEngine = videoEngine,
                isPlaying = isPlaying,
                onTogglePlayback = { isPlaying = !isPlaying },
                modifier = Modifier
                    .width(previewWidth)
                    .aspectRatio(9f / 16f)
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        PlaybackControls(
            textColor = colors.tx,
            mutedColor = colors.mu,
            isPlaying = isPlaying,
            onTogglePlayback = { isPlaying = !isPlaying },
        )

        Spacer(modifier = Modifier.height(12.dp))

        TimelineCard(
            modifier = Modifier
                .fillMaxWidth()
                .height(212.dp)
        )

        Spacer(modifier = Modifier.height(16.dp))

        BottomToolbar(
            textColor = colors.tx,
            mutedColor = colors.mu,
            onLayout = onLayout,
            onGameplay = onGameplay,
            onSubtitles = onSubtitles,
            onExport = onExport,
        )
    }
}

@Composable
private fun EditorTopBar(
    textColor: Color,
    mutedColor: Color,
    onBack: () -> Unit,
    onSave: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CircleIconButton(
            icon = Icons.Default.ChevronLeft,
            contentDescription = "Back",
            containerColor = Color.White.copy(alpha = 0.08f),
            tint = textColor,
            onClick = onBack,
        )

        Spacer(modifier = Modifier.width(12.dp))

        Text(
            text = "Morning Vlog.mp4",
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = textColor,
            maxLines = 1,
        )

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircleIconButton(
                icon = Icons.Default.Undo,
                contentDescription = "Undo",
                containerColor = Color.White.copy(alpha = 0.06f),
                tint = mutedColor,
                onClick = {},
            )
            CircleIconButton(
                icon = Icons.Default.Redo,
                contentDescription = "Redo",
                containerColor = Color.White.copy(alpha = 0.06f),
                tint = mutedColor,
                onClick = {},
            )
            Button(
                onClick = onSave,
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Violet,
                    contentColor = Color.White,
                ),
            ) {
                Text(text = "Save", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun VideoPreview(
    videoEngine: VideoEngine,
    isPlaying: Boolean,
    onTogglePlayback: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(Color.Black)
            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(18.dp))
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Box(modifier = Modifier.weight(1f)) {
                GLView(
                    engine = videoEngine,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(Violet)
            )
            GameplayPanel(modifier = Modifier.weight(1f))
        }

        Surface(
            modifier = Modifier.align(Alignment.Center),
            shape = CircleShape,
            color = Color.Black.copy(alpha = 0.42f),
            tonalElevation = 0.dp,
        ) {
            IconButton(
                onClick = onTogglePlayback,
                modifier = Modifier.size(68.dp)
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = if (isPlaying) "Pause" else "Play",
                    tint = Color.White,
                    modifier = Modifier.size(34.dp)
                )
            }
        }
    }
}

@Composable
private fun GameplayPanel(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.background(
            Brush.verticalGradient(
                colors = listOf(
                    Color(0xFF11131D),
                    Color(0xFF1A2030),
                )
            )
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Pill(text = "LIVE", color = Amber)
                Pill(text = "1080P", color = Cyan)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    repeat(3) {
                        Box(
                            modifier = Modifier
                                .size(width = 40.dp, height = 6.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(Color.White.copy(alpha = 0.18f))
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .size(60.dp)
                        .clip(CircleShape)
                        .background(Violet.copy(alpha = 0.22f))
                        .border(1.dp, Violet.copy(alpha = 0.55f), CircleShape)
                )
            }
        }
    }
}

@Composable
private fun Pill(text: String, color: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(color.copy(alpha = 0.18f))
            .border(1.dp, color.copy(alpha = 0.45f), RoundedCornerShape(999.dp))
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Text(
            text = text,
            color = Color.White,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun PlaybackControls(
    textColor: Color,
    mutedColor: Color,
    isPlaying: Boolean,
    onTogglePlayback: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "0:35",
                color = textColor,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
            )
            Spacer(modifier = Modifier.width(12.dp))
            ProgressBar(
                modifier = Modifier.weight(1f),
                progress = 0.35f,
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = "1:40",
                color = mutedColor,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircleIconButton(
                icon = Icons.Default.SkipPrevious,
                contentDescription = "Skip previous",
                containerColor = Color.White.copy(alpha = 0.06f),
                tint = textColor,
                onClick = {},
                size = 46.dp,
                iconSize = 24.dp,
            )
            Spacer(modifier = Modifier.width(14.dp))
            CircleIconButton(
                icon = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                contentDescription = if (isPlaying) "Pause" else "Play",
                containerColor = Violet,
                tint = Color.White,
                onClick = onTogglePlayback,
                size = 58.dp,
                iconSize = 30.dp,
            )
            Spacer(modifier = Modifier.width(14.dp))
            CircleIconButton(
                icon = Icons.Default.SkipNext,
                contentDescription = "Skip next",
                containerColor = Color.White.copy(alpha = 0.06f),
                tint = textColor,
                onClick = {},
                size = 46.dp,
                iconSize = 24.dp,
            )
        }
    }
}

@Composable
private fun ProgressBar(
    progress: Float,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(
        modifier = modifier.height(20.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        val thumbSize = 18.dp
        val clampedProgress = progress.coerceIn(0f, 1f)
        val thumbOffset = (maxWidth - thumbSize) * clampedProgress

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(Color.White.copy(alpha = 0.14f))
        )
        Box(
            modifier = Modifier
                .fillMaxWidth(clampedProgress)
                .height(6.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(Violet)
        )
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .size(thumbSize)
                .align(Alignment.CenterStart)
                .clip(CircleShape)
                .background(Violet)
                .border(2.dp, Color.White, CircleShape)
        )
    }
}

@Composable
private fun TimelineCard(modifier: Modifier = Modifier) {
    val colors = LocalClipStackColors.current
    val tracks = listOf(
        TimelineTrackData("MAIN VIDEO", Violet, 0.04f, 0.72f),
        TimelineTrackData("GAMEPLAY", Green, 0.12f, 0.56f),
        TimelineTrackData("SUBTITLES", Amber, 0.22f, 0.34f),
    )

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = Color.White.copy(alpha = 0.04f),
        border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.06f)),
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp)
        ) {
            val playheadOffset = maxWidth * 0.62f

            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "Timeline",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.tx,
                )
                tracks.forEach { track ->
                    TimelineTrack(track = track)
                }
            }

            Box(
                modifier = Modifier
                    .padding(top = 36.dp)
                    .offset(x = playheadOffset)
                    .fillMaxHeight()
                    .width(2.dp)
                    .background(Cyan)
                    .align(Alignment.TopStart)
            )
            Box(
                modifier = Modifier
                    .offset(x = playheadOffset - 6.dp, y = 26.dp)
                    .size(12.dp)
                    .rotate(45f)
                    .background(Cyan)
                    .align(Alignment.TopStart)
            )
        }
    }
}

@Composable
private fun TimelineTrack(track: TimelineTrackData) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = track.label,
            color = track.color,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(38.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(track.color.copy(alpha = 0.16f))
        ) {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val horizontalPadding = 8.dp
                val clipWidth = (maxWidth - horizontalPadding * 2) * track.widthFraction
                val clipOffset = (maxWidth - horizontalPadding * 2) * track.startFraction

                Box(
                    modifier = Modifier
                        .offset(x = horizontalPadding + clipOffset, y = 4.dp)
                        .width(clipWidth)
                        .height(30.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(track.color)
                )
            }
        }
    }
}

@Composable
private fun BottomToolbar(
    textColor: Color,
    mutedColor: Color,
    onLayout: () -> Unit,
    onGameplay: () -> Unit,
    onSubtitles: () -> Unit,
    onExport: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = Color.White.copy(alpha = 0.06f),
        border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.06f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ToolbarItem(
                icon = Icons.Default.Layers,
                label = "Layout",
                textColor = textColor,
                mutedColor = mutedColor,
                onClick = onLayout,
            )
            ToolbarItem(
                icon = Icons.Default.Videocam,
                label = "Gameplay",
                textColor = textColor,
                mutedColor = mutedColor,
                onClick = onGameplay,
            )
            ToolbarItem(
                icon = Icons.Default.TextFields,
                label = "Subtitles",
                textColor = textColor,
                mutedColor = mutedColor,
                onClick = onSubtitles,
            )
            ToolbarItem(
                icon = Icons.Default.MusicNote,
                label = "Audio",
                textColor = textColor,
                mutedColor = mutedColor,
                onClick = {},
            )
            ToolbarItem(
                icon = Icons.Default.FileDownload,
                label = "Export",
                textColor = Color.White,
                mutedColor = Color.White.copy(alpha = 0.72f),
                onClick = onExport,
                highlighted = true,
            )
        }
    }
}

@Composable
private fun ToolbarItem(
    icon: ImageVector,
    label: String,
    textColor: Color,
    mutedColor: Color,
    onClick: () -> Unit,
    highlighted: Boolean = false,
) {
    Column(
        modifier = Modifier
            .widthIn(min = 58.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (highlighted) VioletDark else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = textColor,
        )
        Text(
            text = label,
            color = if (highlighted) textColor else mutedColor,
            style = MaterialTheme.typography.labelSmall,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
    }
}

@Composable
private fun CircleIconButton(
    icon: ImageVector,
    contentDescription: String,
    containerColor: Color,
    tint: Color,
    onClick: () -> Unit,
    size: androidx.compose.ui.unit.Dp = 40.dp,
    iconSize: androidx.compose.ui.unit.Dp = 20.dp,
) {
    Surface(
        shape = CircleShape,
        color = containerColor,
        tonalElevation = 0.dp,
    ) {
        IconButton(
            onClick = onClick,
            modifier = Modifier.size(size)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = tint,
                modifier = Modifier.size(iconSize)
            )
        }
    }
}

private data class TimelineTrackData(
    val label: String,
    val color: Color,
    val startFraction: Float,
    val widthFraction: Float,
)
