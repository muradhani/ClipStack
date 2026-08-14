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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.clipstack.common.ui.theme.LocalClipStackColors
import com.example.clipstack.feature.editor.EditorIntent

@Composable
fun TimelineTrack(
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
                                curOnIntent(EditorIntent.ScrubStart(touchFraction, isRelative = false))
                                drag(down.id) { change ->
                                    val frac = (change.position.x / trackW).coerceIn(0f, 1f)
                                    curOnIntent(EditorIntent.ScrubUpdate(frac, isRelative = false))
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
