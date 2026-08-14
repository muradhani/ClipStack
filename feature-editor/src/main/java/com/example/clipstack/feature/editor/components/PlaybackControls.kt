package com.example.clipstack.feature.editor.components

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.clipstack.common.ui.theme.ClipStackColors
import com.example.clipstack.common.ui.theme.Violet
import com.example.clipstack.feature.editor.EditorIntent
import com.example.clipstack.feature.editor.EditorUiState

@Composable
fun PlaybackControls(
    state: EditorUiState,
    colors: ClipStackColors,
    onIntent: (EditorIntent) -> Unit,
) {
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
