package com.example.clipstack.feature.editor.components

import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.clipstack.common.ui.theme.ClipStackColors
import com.example.clipstack.common.ui.theme.Violet
import com.example.clipstack.domain.editor.DragMode
import com.example.clipstack.feature.editor.EditorIntent
import com.example.clipstack.feature.editor.EditorUiState

@Composable
fun TrimEditorBar(
    state: EditorUiState,
    videoUri: Uri?,
    colors: ClipStackColors,
    onIntent: (EditorIntent) -> Unit,
) {
    val currentMainStart by rememberUpdatedState(state.mainStart)
    val currentMainEnd by rememberUpdatedState(state.mainEnd)
    val currentIsPlaying by rememberUpdatedState(state.isPlaying)
    val currentOnIntent by rememberUpdatedState(onIntent)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        // Precision times
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceBetween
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
                val trackWidthPx = with(LocalDensity.current) { trackWidth.toPx() }

                // Thumbnails background. Waits for a known duration so the strip isn't
                // decoded once against a zero-length timeline and again for real.
                if (videoUri != null && state.durationMs > 0) {
                    val tileCount = 10
                    val density = LocalDensity.current
                    val tileWidthPx = with(density) { (trackWidth / tileCount).roundToPx() }
                    val tileHeightPx = with(density) { 60.dp.roundToPx() }
                    // Frame i sits at durationMs * i / tileCount, matching the strip layout.
                    val msPerThumb = (state.durationMs / tileCount).coerceAtLeast(1L)

                    val frames = rememberFilmstripFrames(
                        videoUri = videoUri,
                        thumbCount = tileCount,
                        msPerThumb = msPerThumb,
                        durationMs = state.durationMs,
                        tileWidthPx = tileWidthPx,
                        tileHeightPx = tileHeightPx,
                        // The trim bar shows every tile at once, so all of them are wanted.
                        visibleRange = { 0 until tileCount },
                    )

                    Row(modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp))) {
                        repeat(tileCount) { index ->
                            Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                                frames[index]?.let { frame ->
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
                }

                // Overlay for unselected regions
                androidx.compose.foundation.Canvas(modifier = Modifier.fillMaxSize()) {
                    val startX = size.width * state.mainStart
                    val endX = size.width * state.mainEnd
                    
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
                    
                    // Selection frame (Sharp edges)
                    // Top border
                    drawLine(
                        color = Violet,
                        start = androidx.compose.ui.geometry.Offset(startX, 0f),
                        end = androidx.compose.ui.geometry.Offset(endX, 0f),
                        strokeWidth = 2.dp.toPx()
                    )
                    // Bottom border
                    drawLine(
                        color = Violet,
                        start = androidx.compose.ui.geometry.Offset(startX, size.height),
                        end = androidx.compose.ui.geometry.Offset(endX, size.height),
                        strokeWidth = 2.dp.toPx()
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
                            .width(16.dp)
                            .offset(x = trackWidth * state.mainStart - 16.dp)
                            .background(
                                if (state.activeDragMode == DragMode.START) Violet.copy(alpha = 0.85f) else Violet,
                                RoundedCornerShape(topStart = 4.dp, bottomStart = 4.dp)
                            )
                            .pointerInput(Unit) {
                                detectDragGestures(
                                    onDragStart = { 
                                        if (currentIsPlaying) currentOnIntent(EditorIntent.TogglePlayPause)
                                        currentOnIntent(EditorIntent.TrackDragStart(com.example.clipstack.domain.editor.TrackType.MAIN, currentMainStart, 0f))
                                    },
                                    onDragEnd = { 
                                        currentOnIntent(EditorIntent.TrackDragEnd(com.example.clipstack.domain.editor.TrackType.MAIN))
                                    },
                                    onDragCancel = { 
                                        currentOnIntent(EditorIntent.TrackDragEnd(com.example.clipstack.domain.editor.TrackType.MAIN))
                                    }
                                ) { change, dragAmount ->
                                    val delta = dragAmount.x / trackWidthPx
                                    val newStart = (currentMainStart + delta).coerceIn(0f, currentMainEnd - 0.05f)
                                    currentOnIntent(EditorIntent.UpdateTrimPreview(newStart, currentMainEnd, anchorToStart = true))
                                    change.consume()
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Box(modifier = Modifier.width(2.dp).height(16.dp).background(Color.White.copy(alpha = 0.7f)))
                    }

                    // End handle
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .width(16.dp)
                            .offset(x = trackWidth * state.mainEnd)
                            .background(
                                if (state.activeDragMode == DragMode.END) Violet.copy(alpha = 0.85f) else Violet,
                                RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp)
                            )
                            .pointerInput(Unit) {
                                detectDragGestures(
                                    onDragStart = { 
                                        if (currentIsPlaying) currentOnIntent(EditorIntent.TogglePlayPause)
                                        currentOnIntent(EditorIntent.TrackDragStart(com.example.clipstack.domain.editor.TrackType.MAIN, currentMainEnd, 0f))
                                    },
                                    onDragEnd = { 
                                        currentOnIntent(EditorIntent.TrackDragEnd(com.example.clipstack.domain.editor.TrackType.MAIN))
                                    },
                                    onDragCancel = { 
                                        currentOnIntent(EditorIntent.TrackDragEnd(com.example.clipstack.domain.editor.TrackType.MAIN))
                                    }
                                ) { change, dragAmount ->
                                    val delta = dragAmount.x / trackWidthPx
                                    val newEnd = (currentMainEnd + delta).coerceIn(currentMainStart + 0.05f, 1f)
                                    currentOnIntent(EditorIntent.UpdateTrimPreview(currentMainStart, newEnd, anchorToStart = false))
                                    change.consume()
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Box(modifier = Modifier.width(2.dp).height(16.dp).background(Color.White.copy(alpha = 0.7f)))
                    }
                }
            }
        }
    }
}
