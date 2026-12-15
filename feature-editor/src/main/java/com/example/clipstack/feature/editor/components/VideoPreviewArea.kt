package com.example.clipstack.feature.editor.components

import androidx.compose.foundation.BorderStroke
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
import com.example.clipstack.common.ui.theme.MonoFont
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
    modifier: Modifier = Modifier,
    showCropGuides: Boolean = false,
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
                .clip(RoundedCornerShape(16.dp))
                .background(Color.Black),
        ) {
            GLView(
                engine = videoEngine,
                modifier = Modifier.fillMaxSize(),
            )
            if (showCropGuides) CropGuides(Modifier.fillMaxSize().padding(10.dp))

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
                        color = Color.Black.copy(alpha = 0.65f),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.4f)),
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

            // Aspect ratio badge (tap to change)
            run {
                val ratioLabel = when {
                    kotlin.math.abs(state.aspectRatio - 9f/16f) < 0.05f -> "9:16"
                    kotlin.math.abs(state.aspectRatio - 16f/9f) < 0.05f -> "16:9"
                    kotlin.math.abs(state.aspectRatio - 1f) < 0.05f -> "1:1"
                    kotlin.math.abs(state.aspectRatio - 4f/5f) < 0.05f -> "4:5"
                    kotlin.math.abs(state.aspectRatio - 21f/9f) < 0.05f -> "21:9"
                    kotlin.math.abs(state.aspectRatio - 4f/3f) < 0.05f -> "4:3"
                    else -> "Custom"
                }
                Surface(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp),
                    shape = RoundedCornerShape(6.dp),
                    color = Color.Black.copy(alpha = 0.75f),
                    onClick = onAspectRatio,
                ) {
                    Text(
                        text = ratioLabel,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        color = Color.White,
                        fontSize = 12.sp,
                        fontFamily = MonoFont,
                    )
                }
            }
        }
    }
}

/** Rule-of-thirds grid and corner brackets shown while the Crop tool is open. */
@Composable
private fun CropGuides(modifier: Modifier = Modifier) {
    androidx.compose.foundation.Canvas(modifier = modifier) {
        val line = Color.White.copy(alpha = 0.55f)
        val thin = 1.dp.toPx()
        for (i in 1..2) {
            val x = size.width * i / 3f
            val y = size.height * i / 3f
            drawLine(line, androidx.compose.ui.geometry.Offset(x, 0f), androidx.compose.ui.geometry.Offset(x, size.height), thin)
            drawLine(line, androidx.compose.ui.geometry.Offset(0f, y), androidx.compose.ui.geometry.Offset(size.width, y), thin)
        }
        val arm = 22.dp.toPx()
        val bracket = 3.dp.toPx()
        fun corner(cx: Float, cy: Float, dx: Float, dy: Float) {
            drawLine(Color.White, androidx.compose.ui.geometry.Offset(cx, cy), androidx.compose.ui.geometry.Offset(cx + dx * arm, cy), bracket)
            drawLine(Color.White, androidx.compose.ui.geometry.Offset(cx, cy), androidx.compose.ui.geometry.Offset(cx, cy + dy * arm), bracket)
        }
        corner(0f, 0f, 1f, 1f)
        corner(size.width, 0f, -1f, 1f)
        corner(0f, size.height, 1f, -1f)
        corner(size.width, size.height, -1f, -1f)
    }
}
