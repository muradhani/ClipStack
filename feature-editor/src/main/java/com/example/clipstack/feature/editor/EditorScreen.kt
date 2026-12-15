package com.example.clipstack.feature.editor

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.clipstack.common.ui.theme.LocalClipStackColors
import com.example.clipstack.core.renderer.VideoEngine
import com.example.clipstack.domain.LayoutType
import com.example.clipstack.feature.editor.components.*

@Composable
fun EditorScreen(
    videoEngine: VideoEngine,
    videoUri: Uri?,
    onBack: () -> Unit,
    onExport: () -> Unit,
    layout: LayoutType,
    mainName: String,
    gameplayName: String?,
    onSetLayout: (LayoutType) -> Unit,
    onSwap: () -> Unit,
    onPickMain: () -> Unit,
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

    var selectedTool by rememberSaveable { mutableStateOf<EditorTool?>(null) }
    var aiOpen by remember { mutableStateOf(false) }
    var ratio by remember { mutableStateOf(videoEngine.getOutputAspectRatio()) }
    var volume by remember { mutableStateOf(videoEngine.getVolume()) }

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
            ThumbnailTimeline(state, videoUri, colors, onIntent)
            when (selectedTool) {
                null, EditorTool.Trim -> Unit
                else -> EditorPanelCard(colors) {
                    when (selectedTool) {
                        EditorTool.Layout -> LayoutPanel(
                            layout = layout,
                            hasGameplay = state.hasGameplay,
                            mainName = mainName,
                            gameplayName = gameplayName,
                            colors = colors,
                            onLayout = onSetLayout,
                            onSwap = onSwap,
                            onPickMain = onPickMain,
                            onPickGameplay = onGameplay,
                        )
                        EditorTool.Crop -> CropPanel(
                            currentWidth = ratio.first,
                            currentHeight = ratio.second,
                            colors = colors,
                            onRatio = { w, h ->
                                videoEngine.setOutputAspectRatio(w, h)
                                ratio = w to h
                                onIntent(EditorIntent.UpdateAspectRatio(0f, 0f))
                            },
                            onMore = onAspectRatio,
                        )
                        EditorTool.Audio -> AudioPanel(
                            volume = volume,
                            colors = colors,
                            onVolume = {
                                volume = it
                                videoEngine.setVolume(it)
                            },
                            onMore = onAudio,
                        )
                        EditorTool.Text -> TextPanel(colors, onSubtitles)
                        else -> SoonPanel(selectedTool!!, colors)
                    }
                }
            }
            EditorToolBar(
                selected = selectedTool,
                trimActive = false,
                colors = colors,
                onSelect = { tool ->
                    if (tool == EditorTool.Trim) {
                        selectedTool = null
                        onIntent(EditorIntent.SetTrimMode(true))
                    } else {
                        selectedTool = if (selectedTool == tool) null else tool
                        if (tool == EditorTool.Crop) ratio = videoEngine.getOutputAspectRatio()
                        if (tool == EditorTool.Audio) volume = videoEngine.getVolume()
                    }
                },
                onAi = { aiOpen = true },
                modifier = Modifier.padding(top = 4.dp),
            )
        }

        if (aiOpen) AiAssistantSheet(colors) { aiOpen = false }
        
        if (state.isTrimMode) {
            Spacer(Modifier.height(16.dp))
        }
    }
}
