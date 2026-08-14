package com.example.clipstack.feature.editor

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.clipstack.common.ui.theme.Cyan
import com.example.clipstack.common.ui.theme.Green
import com.example.clipstack.common.ui.theme.LocalClipStackColors
import com.example.clipstack.common.ui.theme.Violet
import com.example.clipstack.common.ui.theme.Amber
import com.example.clipstack.core.renderer.VideoEngine
import com.example.clipstack.domain.editor.TrackType
import com.example.clipstack.feature.editor.components.*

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
        EditorTopBar(
            state = state,
            projectTitle = projectTitle,
            colors = colors,
            onBack = onBack,
            onExport = onExport,
            onIntent = onIntent
        )

        VideoPreviewArea(
            state = state,
            videoEngine = videoEngine,
            onIntent = onIntent,
            onAspectRatio = onAspectRatio,
            onSubtitles = onSubtitles,
            hitTestSubtitle = { x, y -> viewModel.hitTestSubtitle(x, y) },
            modifier = Modifier.weight(1f)
        )

        if (state.isTrimMode) {
            TrimControls(state, colors, onIntent)
            TrimEditorBar(state, videoUri, colors, onIntent)
        } else {
            PlaybackControls(state, colors, onIntent)
            TimelineCard(state, projectTitle, colors, onIntent)
            BottomToolbar(state, colors, onLayout, onGameplay, onSubtitles, onAudio, onExport, onIntent)
        }
        
        if (state.isTrimMode) {
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun TimelineCard(
    state: EditorUiState,
    projectTitle: String,
    colors: com.example.clipstack.common.ui.theme.ClipStackColors,
    onIntent: (EditorIntent) -> Unit
) {
    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
        val absoluteProg = if (state.durationMs > 0) state.currentTimeMs.toFloat() / state.durationMs.toFloat() else 0f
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
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    TimelineTrack("MAIN VIDEO", projectTitle, Violet,
                        track = TrackType.MAIN,
                        startFraction = state.mainStart, endFraction = state.mainEnd,
                        isDragging = false,
                        durationMs = state.durationMs,
                        isEditable = false,
                        onIntent = onIntent,
                    )
                    if (state.hasGameplay) {
                        TimelineTrack("GAMEPLAY", "Gameplay overlay", Green,
                            track = TrackType.GAME,
                            startFraction = state.gameStart, endFraction = state.gameEnd,
                            isDragging = false,
                            durationMs = state.durationMs,
                            isEditable = false,
                            onIntent = onIntent,
                        )
                    }
                    if (state.hasSubs) {
                        TimelineTrack("SUBTITLES", "Text overlay", Amber,
                            track = TrackType.SUB,
                            startFraction = state.subStart, endFraction = state.subEnd,
                            isDragging = false,
                            durationMs = state.durationMs,
                            isEditable = false,
                            onIntent = onIntent,
                        )
                    }
                }

                BoxWithConstraints(modifier = Modifier.matchParentSize()) {
                    val trackStart = 72.dp
                    val trackWidth = maxWidth - trackStart
                    val playheadX = trackStart + trackWidth * absoluteProg.coerceIn(0f, 1f)
                    Box(
                        modifier = Modifier
                            .offset(x = playheadX - 1.dp)
                            .width(2.dp)
                            .fillMaxHeight()
                            .background(Cyan.copy(alpha = 0.9f)),
                    )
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

@Composable
private fun BottomToolbar(
    state: EditorUiState,
    colors: com.example.clipstack.common.ui.theme.ClipStackColors,
    onLayout: () -> Unit,
    onGameplay: () -> Unit,
    onSubtitles: () -> Unit,
    onAudio: () -> Unit,
    onExport: () -> Unit,
    onIntent: (EditorIntent) -> Unit
) {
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
}
