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
import com.example.clipstack.data.ProjectRepository
import com.example.clipstack.data.SettingsRepository
import com.example.clipstack.domain.LayoutType
import com.example.clipstack.core.renderer.EditorEngine
import com.example.clipstack.session.EditorSessionCoordinator
import org.koin.android.ext.android.inject

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val videoEngine: VideoEngine by inject()
    private val editorEngine: EditorEngine by inject()
    private val projectRepository: ProjectRepository by inject()
    private val settingsRepository: SettingsRepository by inject()
    private val editorSessionCoordinator: EditorSessionCoordinator by inject()
    private val sessionState = mutableStateOf(EditorSessionCoordinator.EditorSessionState())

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
                                sessionState.value = editorSessionCoordinator.startNewProject(sessionState.value)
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
                                sessionState.value = sessionState.value.copy(isLoadingProject = true)
                                val restored = editorSessionCoordinator.restoreProject(project, ::resolveFileName)
                                sessionState.value = restored.state
                                if (restored.openEditor) {
                                    navController.navigate("editor") { popUpTo("home") }
                                }
                            }
                        )
                    }
                    composable("picker") {
                        MediaPickerScreen(
                            onMediaSelected = { item ->
                                if (sessionState.value.isPickingGameplay) {
                                    sessionState.value = editorSessionCoordinator.onGameplayMediaSelected(sessionState.value, item.uri)
                                    navController.navigate("layout")
                                } else {
                                    sessionState.value = editorSessionCoordinator.onMainMediaSelected(sessionState.value, item.uri, ::resolveFileName)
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
                                sessionState.value = editorSessionCoordinator.applyLayout(sessionState.value, layout)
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
                                saveCurrentProject(sessionState.value)
                                navController.popBackStack()
                            },
                            onExport = {
                                saveCurrentProject(sessionState.value)
                                navController.navigate("export")
                            },
                            onLayout = { navController.navigate("layout") },
                            onGameplay = {
                                sessionState.value = editorSessionCoordinator.beginGameplayPicker(sessionState.value)
                                navController.navigate("picker")
                            },
                            onSubtitles = { navController.navigate("transcription") },
                            onAudio = { navController.navigate("audio") },
                            onAspectRatio = { navController.navigate("aspect_ratio") },
                            previewAspectRatio = sessionState.value.aspectRatio,
                            projectTitle = sessionState.value.videoFileName,
                        )
                    }
                    composable("transcription") {
                        TranscriptionScreen(
                            videoEngine = videoEngine,
                            videoUri = sessionState.value.currentVideoUri,
                            onBack = { navController.popBackStack() },
                            onApplySubtitles = { segments ->
                                segments.forEach { seg ->
                                    editorSessionCoordinator.addSubtitle(seg.text)
                                }
                                navController.popBackStack()
                            }
                        )
                    }
                    composable("subtitles") {
                        SubtitleScreen(
                            onBack = { navController.popBackStack() },
                            onSave = { text, style, color, posY ->
                                editorSessionCoordinator.addSubtitle(text, color, posY / 100f)
                                navController.popBackStack()
                            }
                        )
                    }
                    composable("audio") {
                        AudioScreen(
                            videoEngine = videoEngine,
                            editorEngine = editorEngine,
                            onBack = { navController.popBackStack() },
                            onPickBackgroundMusic = {
                                onMusicPicked = { uri ->
                                    editorSessionCoordinator.setBackgroundMusic(uri)
                                }
                                musicPickerLauncher.launch("audio/*")
                            }
                        )
                    }
                    composable("aspect_ratio") {
                        AspectRatioScreen(
                            onBack = { navController.popBackStack() },
                            onApply = { w, h ->
                                sessionState.value = editorSessionCoordinator.applyAspectRatio(sessionState.value, w, h)
                                navController.popBackStack()
                            }
                        )
                    }
                    composable("export") {
                        val exportViewModel: ExportViewModel by inject()
                        val durationMs = videoEngine.getDurationMs()
                        val (trimStart, trimEnd) = editorSessionCoordinator.currentTrimRange()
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
                if (sessionState.value.isLoadingProject) {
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

    private fun saveCurrentProject(state: EditorSessionCoordinator.EditorSessionState) {
        editorSessionCoordinator.buildSavePayload(state)?.let { saved ->
            lifecycleScope.launch(Dispatchers.IO) { projectRepository.saveProject(saved) }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        videoEngine.release()
    }
}
