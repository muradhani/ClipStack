package com.example.clipstack.feature.editor.components

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.clipstack.common.ui.GLView
import com.example.clipstack.common.ui.theme.Violet
import com.example.clipstack.core.renderer.VideoEngine
import com.example.clipstack.feature.editor.EditorIntent
import com.example.clipstack.feature.editor.EditorUiState

@Composable
fun VideoPreviewArea(
    state: EditorUiState,
    videoEngine: VideoEngine,
    onIntent: (EditorIntent) -> Unit,
    onAspectRatio: () -> Unit,
    onSubtitles: () -> Unit,
    hitTestSubtitle: (Float, Float) -> Boolean,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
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
                    
                    val rectWidth = subtitleSize.width * size.width
                    val rectHeight = subtitleSize.height * size.height
                    
                    drawRect(
                        color = Violet.copy(alpha = 0.6f),
                        topLeft = androidx.compose.ui.geometry.Offset(centerX - rectWidth/2, centerY - rectHeight/2),
                        size = androidx.compose.ui.geometry.Size(rectWidth, rectHeight),
                        style = Stroke(
                            width = 2.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 10f), 0f)
                        )
                    )
                    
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
                            style = Stroke(width = 1.5.dp.toPx())
                        )
                    }
                }
            }

            // Gesture overlay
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
                            
                            if (!state.isTrimMode && hitTestSubtitle(xFrac, yFrac)) {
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
                                
                                if (!hasMoved) {
                                    onSubtitles()
                                }
                            } else {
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
}
