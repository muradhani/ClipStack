package com.example.clipstack

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.*
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.clipstack.common.ui.theme.ClipStackTheme
import com.example.clipstack.core.renderer.VideoEngine
import com.example.clipstack.core.renderer.CompositionEngine
import com.example.clipstack.feature.editor.EditorScreen
import com.example.clipstack.feature.editor.AudioScreen
import com.example.clipstack.feature.editor.AspectRatioScreen
import com.example.clipstack.feature.editor.TranscriptionScreen
import com.example.clipstack.feature.editor.SubtitleScreen
import com.example.clipstack.feature.export.ExportScreen
import com.example.clipstack.feature.export.ExportViewModel
import com.example.clipstack.feature.home.HomeScreen
import com.example.clipstack.feature.home.SplashScreen
import com.example.clipstack.feature.project.LayoutSelectionScreen
import com.example.clipstack.feature.project.MediaPickerScreen
import com.example.clipstack.feature.settings.SettingsScreen
import com.example.clipstack.domain.LayoutType
import com.example.clipstack.data.ProjectRepository
import org.koin.android.ext.android.inject

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.UUID

class MainActivity : ComponentActivity() {

    private val videoEngine: VideoEngine by inject()
    private val projectRepository: ProjectRepository by inject()
    private val scope = CoroutineScope(Dispatchers.IO)
    private var currentProjectId: String = UUID.randomUUID().toString()

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { }

    private var onMusicPicked: ((Uri) -> Unit)? = null
    private val musicPickerLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        uri?.let { onMusicPicked?.invoke(it) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestPermissions()

        setContent {
            val systemDark = isSystemInDarkTheme()
            var isDark by remember { mutableStateOf(systemDark) }

            ClipStackTheme(darkTheme = isDark) {
                val navController = rememberNavController()
                // Tracks whether the picker is being opened for a gameplay video
                var isPickingGameplay by remember { mutableStateOf(false) }
                // Track the current main video URI for transcription
                var currentVideoUri by remember { mutableStateOf<Uri?>(null) }
                // Track output aspect ratio for preview
                var aspectRatio by remember { mutableStateOf(9f / 16f) }

                NavHost(navController = navController, startDestination = "splash") {
                    composable("splash") {
                        SplashScreen(
                            onFinished = {
                                navController.navigate("home") {
                                    popUpTo("splash") { inclusive = true }
                                }
                            }
                        )
                    }
                    composable("home") {
                        val recentProjects by projectRepository.recentProjects
                            .collectAsState(initial = emptyList())
                        HomeScreen(
                            onNewProject = {
                                currentProjectId = UUID.randomUUID().toString()
                                isPickingGameplay = false
                                navController.navigate("picker")
                            },
                            onOpenSettings = { navController.navigate("settings") },
                            recentProjects = recentProjects.map { p ->
                                com.example.clipstack.feature.home.RecentProjectItem(
                                    id = p.id,
                                    name = p.name,
                                    createdAt = p.createdAt
                                )
                            },
                            onOpenProject = { projectId ->
                                val project = recentProjects.find { it.id == projectId } ?: return@HomeScreen
                                currentProjectId = projectId
                                // Restore project state into the engine
                                project.mainVideoUri?.let { uri ->
                                    currentVideoUri = Uri.parse(uri)
                                    videoEngine.loadVideo(Uri.parse(uri))
                                }
                                project.gameplayVideoUri?.let { uri ->
                                    (videoEngine as? CompositionEngine)?.addGameplayVideo(Uri.parse(uri))
                                }
                                val layout = try { LayoutType.valueOf(project.layout) } catch (_: Exception) { LayoutType.FULL_SCREEN }
                                (videoEngine as? CompositionEngine)?.setLayout(layout)
                                (videoEngine as? CompositionEngine)?.setOutputAspectRatio(project.aspectRatioW, project.aspectRatioH)
                                aspectRatio = project.aspectRatioW / project.aspectRatioH
                                videoEngine.setMainTrimFraction(project.trimStart, project.trimEnd)
                                project.bgMusicUri?.let { uri ->
                                    (videoEngine as? CompositionEngine)?.setBackgroundMusic(Uri.parse(uri))
                                    (videoEngine as? CompositionEngine)?.setBackgroundMusicVolume(project.bgMusicVolume)
                                }
                                project.subtitles.forEach { text ->
                                    (videoEngine as? CompositionEngine)?.addSubtitle(text)
                                }
                                navController.navigate("editor") { popUpTo("home") }
                            }
                        )
                    }
                    composable("picker") {
                        MediaPickerScreen(
                            onMediaSelected = { item ->
                                if (isPickingGameplay) {
                                    (videoEngine as? CompositionEngine)?.addGameplayVideo(item.uri)
                                    isPickingGameplay = false
                                    navController.navigate("layout")
                                } else {
                                    currentVideoUri = item.uri
                                    videoEngine.loadVideo(item.uri)
                                    (videoEngine as? CompositionEngine)?.setLayout(LayoutType.FULL_SCREEN)
                                    navController.navigate("editor") {
                                        popUpTo("home")
                                    }
                                }
                            },
                            onBack = { navController.popBackStack() }
                        )
                    }
                    composable("layout") {
                        LayoutSelectionScreen(
                            onLayoutSelected = { layout ->
                                (videoEngine as? CompositionEngine)?.setLayout(layout)
                                // Pop back to editor if it's already on the stack
                                val popped = navController.popBackStack("editor", inclusive = false)
                                if (!popped) {
                                    navController.navigate("editor") {
                                        popUpTo("home")
                                    }
                                }
                            },
                            onBack = { navController.popBackStack() }
                        )
                    }
                    composable("editor") {
                        EditorScreen(
                            videoEngine = videoEngine,
                            onBack = {
                                saveCurrentProject()
                                navController.popBackStack()
                            },
                            onExport = {
                                saveCurrentProject()
                                navController.navigate("export")
                            },
                            onLayout = { navController.navigate("layout") },
                            onGameplay = {
                                isPickingGameplay = true
                                navController.navigate("picker")
                            },
                            onSubtitles = { navController.navigate("transcription") },
                            onAudio = { navController.navigate("audio") },
                            onAspectRatio = { navController.navigate("aspect_ratio") },
                            previewAspectRatio = aspectRatio,
                        )
                    }
                    composable("transcription") {
                        TranscriptionScreen(
                            videoEngine = videoEngine,
                            videoUri = currentVideoUri,
                            onBack = { navController.popBackStack() },
                            onApplySubtitles = { segments ->
                                segments.forEach { seg ->
                                    (videoEngine as? CompositionEngine)?.addSubtitle(seg.text)
                                }
                                navController.popBackStack()
                            }
                        )
                    }
                    composable("subtitles") {
                        SubtitleScreen(
                            onBack = { navController.popBackStack() },
                            onSave = { text, style, color, posY ->
                                (videoEngine as? CompositionEngine)?.addSubtitle(text)
                                navController.popBackStack()
                            }
                        )
                    }
                    composable("audio") {
                        AudioScreen(
                            videoEngine = videoEngine,
                            onBack = { navController.popBackStack() },
                            onPickBackgroundMusic = {
                                onMusicPicked = { uri ->
                                    (videoEngine as? CompositionEngine)?.setBackgroundMusic(uri)
                                }
                                musicPickerLauncher.launch("audio/*")
                            }
                        )
                    }
                    composable("aspect_ratio") {
                        AspectRatioScreen(
                            onBack = { navController.popBackStack() },
                            onApply = { w, h ->
                                aspectRatio = w / h
                                (videoEngine as? CompositionEngine)?.setOutputAspectRatio(w, h)
                                navController.popBackStack()
                            }
                        )
                    }
                    composable("export") {
                        val exportViewModel: ExportViewModel by inject()
                        ExportScreen(
                            viewModel = exportViewModel,
                            onBack = { navController.popBackStack() },
                            onSaveToGallery = {
                                val saved = exportViewModel.saveToGallery()
                                Toast.makeText(
                                    this@MainActivity,
                                    if (saved) "Saved to gallery" else "Save failed",
                                    Toast.LENGTH_SHORT
                                ).show()
                            },
                            onShare = {
                                exportViewModel.createShareIntent()?.let { intent ->
                                    startActivity(Intent.createChooser(intent, "Share video"))
                                }
                            }
                        )
                    }
                    composable("settings") {
                        SettingsScreen(
                            onBack = { navController.popBackStack() },
                            isDarkTheme = isDark,
                            onToggleTheme = { isDark = !isDark }
                        )
                    }
                }
            }
        }
    }

    private fun requestPermissions() {
        val permissions = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(Manifest.permission.READ_MEDIA_VIDEO)
        } else {
            arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        permissionLauncher.launch(permissions)
    }

    private fun saveCurrentProject() {
        val engine = videoEngine as? CompositionEngine ?: return
        val mainUri = engine.getMainVideoUri() ?: return
        val timeline = engine.getTimeline()
        val (trimStart, trimEnd) = engine.getTrimRange()
        val (aw, ah) = engine.getOutputAspectRatio()

        val saved = ProjectRepository.SavedProject(
            id = currentProjectId,
            name = "Project",
            mainVideoUri = mainUri.toString(),
            gameplayVideoUri = timeline.gameplayVideo?.uri?.toString(),
            layout = timeline.layout.name,
            aspectRatioW = aw,
            aspectRatioH = ah,
            trimStart = trimStart,
            trimEnd = trimEnd,
            bgMusicUri = engine.getBackgroundMusicUri()?.toString(),
            bgMusicVolume = engine.getBackgroundMusicVolume(),
            subtitles = timeline.subtitles.map { it.text },
            createdAt = System.currentTimeMillis()
        )
        scope.launch { projectRepository.saveProject(saved) }
    }

    override fun onDestroy() {
        super.onDestroy()
        videoEngine.release()
    }
}
