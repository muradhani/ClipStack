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
import org.koin.android.ext.android.inject

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts

class MainActivity : ComponentActivity() {

    private val videoEngine: VideoEngine by inject()

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { }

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
                        HomeScreen(
                            onNewProject = {
                                isPickingGameplay = false
                                navController.navigate("picker")
                            },
                            onOpenSettings = { navController.navigate("settings") }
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
                            onBack = { navController.popBackStack() },
                            onExport = { navController.navigate("export") },
                            onLayout = { navController.navigate("layout") },
                            onGameplay = {
                                isPickingGameplay = true
                                navController.navigate("picker")
                            },
                            onSubtitles = { navController.navigate("transcription") },
                            onAudio = { navController.navigate("audio") },
                            onAspectRatio = { navController.navigate("aspect_ratio") },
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
                            onBack = { navController.popBackStack() }
                        )
                    }
                    composable("aspect_ratio") {
                        AspectRatioScreen(
                            onBack = { navController.popBackStack() },
                            onApply = { w, h ->
                                // Aspect ratio change - for now just pop back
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

    override fun onDestroy() {
        super.onDestroy()
        videoEngine.release()
    }
}
