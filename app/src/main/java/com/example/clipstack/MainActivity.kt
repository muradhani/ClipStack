package com.example.clipstack

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
import com.example.clipstack.data.SettingsRepository
import org.koin.android.ext.android.inject

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.UUID

class MainActivity : ComponentActivity() {

    private val videoEngine: VideoEngine by inject()
    private val projectRepository: ProjectRepository by inject()
    private val settingsRepository: SettingsRepository by inject()
    private var currentProjectId: String = UUID.randomUUID().toString()

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val denied = results.filterValues { !it }.keys
        if (denied.isNotEmpty()) {
            Toast.makeText(this, "Media access denied — video picker may not work", Toast.LENGTH_LONG).show()
        }
    }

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
            val savedTheme by settingsRepository.isDarkTheme
                .collectAsState(initial = null)
            var isDark by remember { mutableStateOf(systemDark) }
            // Apply persisted theme once loaded
            LaunchedEffect(savedTheme) {
                savedTheme?.let { isDark = it }
            }

            ClipStackTheme(darkTheme = isDark) {
                val navController = rememberNavController()
                // Tracks whether the picker is being opened for a gameplay video
                var isPickingGameplay by remember { mutableStateOf(false) }
                // Track the current main video URI for transcription
                var currentVideoUri by remember { mutableStateOf<Uri?>(null) }
                // Loading overlay for project restore
                var isLoadingProject by remember { mutableStateOf(false) }
                // Display name of the main video file
                var videoFileName by remember { mutableStateOf("Project.mp4") }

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
                                videoEngine.reset()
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
                                isLoadingProject = true
                                videoEngine.reset()
                                currentProjectId = projectId
                                val engine = videoEngine as? CompositionEngine
                                // Restore project state into the engine
                                project.mainVideoUri?.let { uri ->
                                    val parsedUri = Uri.parse(uri)
                                    currentVideoUri = parsedUri
                                    videoFileName = resolveFileName(parsedUri)
                                    videoEngine.loadVideo(parsedUri)
                                }
                                project.gameplayVideoUri?.let { uri ->
                                    engine?.addGameplayVideo(Uri.parse(uri))
                                }
                                val layout = try { LayoutType.valueOf(project.layout) } catch (_: Exception) { LayoutType.FULL_SCREEN }
                                engine?.setLayout(layout)
                                engine?.setOutputAspectRatio(project.aspectRatioW, project.aspectRatioH)
                                videoEngine.setMainTrimFraction(project.trimStart, project.trimEnd)
                                project.bgMusicUri?.let { uri ->
                                    engine?.setBackgroundMusic(Uri.parse(uri))
                                    engine?.setBackgroundMusicVolume(project.bgMusicVolume)
                                }
                                project.subtitles.forEach { text ->
                                    engine?.addSubtitle(text)
                                }
                                isLoadingProject = false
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
                                    videoFileName = resolveFileName(item.uri)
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
                            projectTitle = videoFileName,
                            videoUri = currentVideoUri
                        )
                    }
                    composable("transcription") {
                        TranscriptionScreen(
                            videoEngine = videoEngine,
                            videoUri = currentVideoUri,
                            onBack = { navController.popBackStack() },
                            onApplySubtitles = { segments ->
                                val engine = videoEngine as? CompositionEngine
                                engine?.clearSubtitles()
                                segments.forEach { seg ->
                                    engine?.addSubtitle(
                                        text = seg.text,
                                        startTimeMs = seg.startMs,
                                        endTimeMs = seg.endMs
                                    )
                                }
                                navController.popBackStack()
                            }
                        )
                    }
                    composable("subtitles") {
                        SubtitleScreen(
                            onBack = { navController.popBackStack() },
                            onSave = { text, style, color, posY ->
                                (videoEngine as? CompositionEngine)?.addSubtitle(
                                    text = text,
                                    color = color,
                                    positionY = posY / 100f
                                )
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
                    composable("aspect_ratio") { backStackEntry ->
                        // Dynamically fetch the current ratio every time this destination is navigated to
                        val (curW, curH) = remember(backStackEntry) { videoEngine.getOutputAspectRatio() }
                        AspectRatioScreen(
                            initialWidth = curW,
                            initialHeight = curH,
                            onBack = { navController.popBackStack() },
                            onApply = { w, h ->
                                (videoEngine as? CompositionEngine)?.setOutputAspectRatio(w, h)
                                navController.popBackStack()
                            }
                        )
                    }
                    composable("export") {
                        val exportViewModel: ExportViewModel by inject()
                        val durationMs = videoEngine.getDurationMs()
                        val (trimStart, trimEnd) = videoEngine.getMainTrimRange()
                        val trimmedDurationMs = ((trimEnd - trimStart) * durationMs).toLong()
                        ExportScreen(
                            viewModel = exportViewModel,
                            onBack = { navController.popBackStack() },
                            videoDurationMs = trimmedDurationMs,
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
                        val hwAccel by settingsRepository.isHardwareAcceleration
                            .collectAsState(initial = true)
                        val notifs by settingsRepository.isNotificationsEnabled
                            .collectAsState(initial = true)
                        SettingsScreen(
                            onBack = { navController.popBackStack() },
                            isDarkTheme = isDark,
                            onToggleTheme = {
                                isDark = !isDark
                                lifecycleScope.launch(Dispatchers.IO) { settingsRepository.setDarkTheme(isDark) }
                            },
                            hardwareAccelerationEnabled = hwAccel,
                            onHardwareAccelerationChanged = { enabled ->
                                lifecycleScope.launch(Dispatchers.IO) { settingsRepository.setHardwareAcceleration(enabled) }
                            },
                            notificationsEnabled = notifs,
                            onNotificationsChanged = { enabled ->
                                lifecycleScope.launch(Dispatchers.IO) { settingsRepository.setNotificationsEnabled(enabled) }
                            }
                        )
                    }
                }

                // Loading overlay for project restore
                if (isLoadingProject) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.5f)),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            color = com.example.clipstack.common.ui.theme.Violet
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

    private fun resolveFileName(uri: Uri): String {
        return try {
            contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            } ?: uri.lastPathSegment ?: "Project.mp4"
        } catch (_: Exception) {
            uri.lastPathSegment ?: "Project.mp4"
        }
    }

    private fun saveCurrentProject() {
        val engine = videoEngine as? CompositionEngine ?: return
        val mainUri = engine.getMainVideoUri() ?: return
        val timeline = engine.getTimeline()
        val (trimStart, trimEnd) = engine.getMainTrimRange()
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
        lifecycleScope.launch(Dispatchers.IO) { projectRepository.saveProject(saved) }
    }

    override fun onDestroy() {
        super.onDestroy()
        videoEngine.release()
    }
}
