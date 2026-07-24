package com.example.clipstack

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.clipstack.common.ui.theme.ClipStackTheme
import com.example.clipstack.core.renderer.VideoEngine
import com.example.clipstack.feature.home.HomeScreen
import com.example.clipstack.feature.editor.EditorScreen
import org.koin.android.ext.android.inject

import android.Manifest
import android.os.Build
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import com.example.clipstack.core.renderer.CompositionEngine
import com.example.clipstack.feature.project.MediaPickerScreen
import com.example.clipstack.feature.project.LayoutSelectionScreen

class MainActivity : ComponentActivity() {

    private val videoEngine: VideoEngine by inject()

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        // Handle results
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        
        requestPermissions()

        setContent {
            ClipStackTheme {
                val navController = rememberNavController()
                NavHost(navController = navController, startDestination = "home") {
                    composable("home") {
                        HomeScreen(
                            onNewProject = { navController.navigate("picker") },
                            onOpenSettings = { /* navController.navigate("settings") */ }
                        )
                    }
                    composable("picker") {
                        MediaPickerScreen(
                            onMediaSelected = { item ->
                                videoEngine.loadVideo(item.uri)
                                navController.navigate("layout")
                            },
                            onBack = { navController.popBackStack() }
                        )
                    }
                    composable("layout") {
                        LayoutSelectionScreen(
                            onLayoutSelected = { layout ->
                                (videoEngine as? CompositionEngine)?.setLayout(layout)
                                navController.navigate("editor")
                            },
                            onBack = { navController.popBackStack() }
                        )
                    }
                    composable("editor") {
                        EditorScreen(
                            videoEngine = videoEngine,
                            onBack = { navController.popBackStack() },
                            onExport = { /* navController.navigate("export") */ }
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
