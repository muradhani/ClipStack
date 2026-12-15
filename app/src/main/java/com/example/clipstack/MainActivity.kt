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
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.core.net.toUri
import androidx.core.view.WindowCompat
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.clipstack.common.ui.theme.ClipStackTheme
import com.example.clipstack.core.renderer.EditorEngine
import com.example.clipstack.feature.editor.EditorScreen
import com.example.clipstack.feature.editor.AudioScreen
import com.example.clipstack.feature.editor.AspectRatioScreen
import com.example.clipstack.feature.editor.TranscriptionScreen
import com.example.clipstack.feature.export.ExportController
import com.example.clipstack.feature.export.ExportScreen
import com.example.clipstack.feature.export.ExportViewModel
import com.example.clipstack.feature.home.HomeScreen
import com.example.clipstack.feature.home.SplashScreen
import com.example.clipstack.feature.project.LayoutSelectionScreen
import com.example.clipstack.feature.project.MediaPickerScreen
import com.example.clipstack.feature.settings.SettingsScreen
import com.example.clipstack.domain.LayoutType
import com.example.clipstack.domain.GameplayClip
import com.example.clipstack.data.ProjectRepository
import com.example.clipstack.data.SettingsRepository
import com.example.clipstack.data.BillingManager
import com.example.clipstack.core.media.GameplayLibraryRepository
import com.example.clipstack.core.media.ClipDownload
import org.koin.android.ext.android.inject

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.UUID

class MainActivity : ComponentActivity() {

    private val videoEngine: EditorEngine by inject()
    private val projectRepository: ProjectRepository by inject()
    private val settingsRepository: SettingsRepository by inject()
    private val projectSessionCoordinator: ProjectSessionCoordinator by inject()

    /**
     * Identifies the project row that the current editing session writes to.
     * Restored across process death so a low-memory kill does not orphan the
     * user's work under a brand new id.
     */
    private var currentProjectId: String = UUID.randomUUID().toString()

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val mediaPermissions = setOf(
            Manifest.permission.READ_MEDIA_VIDEO,
            Manifest.permission.READ_EXTERNAL_STORAGE
        )
        val mediaDenied = results.any { (permission, granted) ->
            !granted && permission in mediaPermissions
        }
        if (mediaDenied) {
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
        savedInstanceState?.getString(KEY_PROJECT_ID)?.let { currentProjectId = it }
        enableEdgeToEdge()
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        window.isNavigationBarContrastEnforced = false
        requestPermissions()

        lifecycleScope.launch {
            settingsRepository.isProUser.collect { isPro ->
                videoEngine.setProStatus(isPro)
            }
        }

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
                var isPickingGameplay by rememberSaveable { mutableStateOf(false) }
                // Layout chosen from a Home template, applied once the videos it needs are picked.
                var pendingTemplateLayout by rememberSaveable { mutableStateOf<LayoutType?>(null) }
                // Track the current main video URI for transcription
                var currentVideoUri by rememberSaveable(stateSaver = UriSaver) {
                    mutableStateOf<Uri?>(null)
                }
                // Loading overlay for project restore
                var isLoadingProject by remember { mutableStateOf(false) }
                // Download percent of a library clip picked from Home (-1 = unknown size);
                // null when no download is running.
                var gameplayDownloadPercent by remember { mutableStateOf<Int?>(null) }
                // Display name of the main video file
                var videoFileName by rememberSaveable { mutableStateOf("Project.mp4") }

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
                        val startNewProject = { template: LayoutType? ->
                            currentProjectId = UUID.randomUUID().toString()
                            isPickingGameplay = false
                            pendingTemplateLayout = template
                            videoEngine.reset()
                            // Export state is process-wide, so drop any
                            // finished export from the previous project.
                            ExportController.reset()
                            navController.navigate("picker")
                        }
                        HomeScreen(
                            onNewProject = { startNewProject(null) },
                            onTemplateSelected = { layout -> startNewProject(layout) },
                            onOpenSettings = { navController.navigate("settings") },
                            onToggleTheme = {
                                isDark = !isDark
                                lifecycleScope.launch(Dispatchers.IO) { settingsRepository.setDarkTheme(isDark) }
                            },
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
                                currentProjectId = projectId
                                pendingTemplateLayout = null
                                val restored = projectSessionCoordinator.restoreProject(project)
                                currentVideoUri = restored.videoUri
                                videoFileName = restored.videoFileName
                                isLoadingProject = false
                                navController.navigate("editor") { popUpTo("home") }
                            },
                            onGameplayClipSelected = { clip ->
                                // Ignore extra taps while a download is already running.
                                if (gameplayDownloadPercent == null) {
                                    gameplayDownloadPercent = -1
                                    lifecycleScope.launch(Dispatchers.Main) {
                                        try {
                                            val repository = GameplayLibraryRepository(this@MainActivity)
                                            repository.download(clip).collect { result ->
                                                when (result) {
                                                    is ClipDownload.Progress ->
                                                        gameplayDownloadPercent = result.percent
                                                    is ClipDownload.Failed -> {
                                                        Toast.makeText(
                                                            this@MainActivity,
                                                            "Download failed: ${result.message}",
                                                            Toast.LENGTH_SHORT
                                                        ).show()
                                                    }
                                                    is ClipDownload.Complete -> {
                                                        // Start a fresh project around the clip; the
                                                        // user then picks the main video, which leads
                                                        // to layout selection and the editor.
                                                        currentProjectId = UUID.randomUUID().toString()
                                                        pendingTemplateLayout = null
                                                        currentVideoUri = null
                                                        isPickingGameplay = false
                                                        videoEngine.reset()
                                                        ExportController.reset()
                                                        videoEngine.addGameplayVideo(result.media.uri)
                                                        navController.navigate("picker")
                                                    }
                                                }
                                            }
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (e: Exception) {
                                            Toast.makeText(this@MainActivity, "Error: ${e.message}", Toast.LENGTH_SHORT).show()
                                        } finally {
                                            gameplayDownloadPercent = null
                                        }
                                    }
                                }
                            }
                        )
                    }
                    composable("picker") {
                        MediaPickerScreen(
                            onMediaSelected = { item ->
                                if (isPickingGameplay) {
                                    videoEngine.addGameplayVideo(item.uri)
                                    isPickingGameplay = false
                                    val template = pendingTemplateLayout
                                    if (template != null) {
                                        pendingTemplateLayout = null
                                        videoEngine.setLayout(template)
                                        navController.navigate("editor") { popUpTo("home") }
                                    } else {
                                        navController.navigate("layout")
                                    }
                                } else {
                                    currentVideoUri = item.uri
                                    videoEngine.loadVideo(item.uri)
                                    videoFileName = item.uri.lastPathSegment ?: "Project.mp4"
                                    val template = pendingTemplateLayout
                                    if (template != null && !videoEngine.hasGameplayVideo() &&
                                        template != LayoutType.FULL_SCREEN
                                    ) {
                                        // Template that needs a gameplay clip: ask for it next.
                                        isPickingGameplay = true
                                        navController.navigate("picker")
                                    } else if (template != null) {
                                        pendingTemplateLayout = null
                                        videoEngine.setLayout(template)
                                        navController.navigate("editor") { popUpTo("home") }
                                    } else if (videoEngine.hasGameplayVideo()) {
                                        // Started from a library clip on Home: choose how the
                                        // two videos are arranged before opening the editor.
                                        navController.navigate("layout")
                                    } else {
                                        videoEngine.setLayout(LayoutType.FULL_SCREEN)
                                        navController.navigate("editor") {
                                            popUpTo("home")
                                        }
                                    }
                                }
                            },
                            onBack = { navController.popBackStack() },
                            title = if (isPickingGameplay) "Add Gameplay Video" else "Select Video",
                            showLibrary = isPickingGameplay
                        )
                    }
                    composable("layout") {
                        LayoutSelectionScreen(
                            onLayoutSelected = { layout ->
                                videoEngine.setLayout(layout)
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
                        // Bumped after a local change (layout, swap) so the names and layout re-read.
                        var editorRevision by remember { mutableIntStateOf(0) }
                        val timeline = remember(editorRevision) { videoEngine.getTimeline() }
                        EditorScreen(
                            videoEngine = videoEngine,
                            onBack = {
                                saveCurrentProject()
                                navController.popBackStack()
                            },
                            onExport = {
                                saveCurrentProject()
                                // Clear a previous run's Done/Error so the export
                                // screen opens on the options, not a stale result.
                                ExportController.reset()
                                navController.navigate("export")
                            },
                            layout = timeline.layout,
                            mainName = timeline.mainVideo?.uri?.lastPathSegment ?: videoFileName,
                            gameplayName = timeline.gameplayVideo?.uri?.lastPathSegment,
                            onSetLayout = { layout ->
                                videoEngine.setLayout(layout)
                                editorRevision++
                            },
                            onSwap = {
                                videoEngine.swapVideos()
                                videoEngine.getTimeline().mainVideo?.uri?.let { uri ->
                                    currentVideoUri = uri
                                    videoFileName = uri.lastPathSegment ?: videoFileName
                                }
                                editorRevision++
                            },
                            onPickMain = {
                                isPickingGameplay = false
                                pendingTemplateLayout = null
                                navController.navigate("picker")
                            },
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
                                videoEngine.setSubtitles(
                                    segments.map { seg ->
                                        com.example.clipstack.domain.Subtitle(
                                            id = java.util.UUID.randomUUID().toString(),
                                            text = seg.text,
                                            startTimeMs = seg.startMs,
                                            endTimeMs = seg.endMs,
                                            positionY = 0.75f,
                                        )
                                    }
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
                                    videoEngine.setBackgroundMusic(uri)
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
                                videoEngine.setOutputAspectRatio(w, h)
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
                                exportViewModel.saveToGallery { saved ->
                                    Toast.makeText(
                                        this@MainActivity,
                                        if (saved) "Saved to gallery" else "Save failed",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            },
                            onShare = {
                                exportViewModel.createShareIntent()?.let { intent ->
                                    startActivity(Intent.createChooser(intent, "Share video"))
                                }
                            },
                            onTikTok = {
                                exportViewModel.createTikTokIntent()?.let { social ->
                                    try {
                                        if (social.targetPackage != null) {
                                            startActivity(social.intent)
                                        } else {
                                            startActivity(Intent.createChooser(social.intent, "Share to TikTok"))
                                        }
                                    } catch (e: Exception) {
                                        Toast.makeText(this@MainActivity, "Couldn't open TikTok", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            },
                            onInstagram = {
                                exportViewModel.createInstagramReelsIntent()?.let { social ->
                                    try {
                                        if (social.targetPackage != null) {
                                            startActivity(social.intent)
                                        } else {
                                            startActivity(Intent.createChooser(social.intent, "Share to Instagram"))
                                        }
                                    } catch (e: Exception) {
                                        Toast.makeText(this@MainActivity, "Couldn't open Instagram", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }
                        )
                    }
                    composable("settings") {
                        val hwAccel by settingsRepository.isHardwareAcceleration
                            .collectAsState(initial = true)
                        val notifs by settingsRepository.isNotificationsEnabled
                            .collectAsState(initial = true)
                        val isPro by settingsRepository.isProUser
                            .collectAsState(initial = false)
                        val billingManager: BillingManager by inject()
                        val proPrice by billingManager.proPrice.collectAsState()
                        val billingError by billingManager.billingError.collectAsState()

                        // Without this a failed or rejected purchase is silent and
                        // the user just taps Upgrade again.
                        LaunchedEffect(billingError) {
                            billingError?.let { message ->
                                Toast.makeText(this@MainActivity, message, Toast.LENGTH_LONG).show()
                                billingManager.clearError()
                            }
                        }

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
                            },
                            isPro = isPro,
                            onUpgrade = { activity ->
                                billingManager.purchasePro(activity)
                            },
                            onRestorePurchases = {
                                billingManager.restorePurchases(userInitiated = true)
                            },
                            proPrice = proPrice
                        )
                    }
                }

                // Loading overlay for project restore / gameplay clip download
                val downloadPercent = gameplayDownloadPercent
                if (isLoadingProject || downloadPercent != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.5f))
                            // Swallow touches so the screen underneath stays inert.
                            .pointerInput(Unit) {},
                        contentAlignment = Alignment.Center
                    ) {
                        if (downloadPercent != null && downloadPercent >= 0) {
                            CircularProgressIndicator(
                                progress = { downloadPercent / 100f },
                                color = com.example.clipstack.common.ui.theme.Violet
                            )
                        } else {
                            CircularProgressIndicator(
                                color = com.example.clipstack.common.ui.theme.Violet
                            )
                        }
                    }
                }
            }
        }
    }

    private fun requestPermissions() {
        val permissions = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissions += Manifest.permission.READ_MEDIA_VIDEO
            // Required for the transcription and export progress notifications.
            permissions += Manifest.permission.POST_NOTIFICATIONS
        } else {
            permissions += Manifest.permission.READ_EXTERNAL_STORAGE
        }
        permissionLauncher.launch(permissions.toTypedArray())
    }

    private fun saveCurrentProject() {
        val saved = projectSessionCoordinator.buildSavedProject(
            projectId = currentProjectId,
            createdAt = System.currentTimeMillis(),
        ) ?: return
        lifecycleScope.launch(Dispatchers.IO) { projectRepository.saveProject(saved) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_PROJECT_ID, currentProjectId)
    }

    override fun onStop() {
        super.onStop()
        // The process can be killed at any point after this without another
        // callback, so persist whatever the user has edited so far.
        if (!isFinishing) saveCurrentProject()
    }

    override fun onDestroy() {
        super.onDestroy()
        // The engine is a process-scoped singleton, so a configuration change
        // (rotation, theme switch) must not tear down its decoders and GL
        // context — only a genuine teardown of the activity should.
        if (isFinishing) {
            videoEngine.release()
        }
    }

    private companion object {
        const val KEY_PROJECT_ID = "clipstack.currentProjectId"
    }
}

/** Persists a [Uri] across process death as its string form. */
private val UriSaver: Saver<Uri?, String> = Saver(
    save = { it?.toString() },
    restore = { it.toUri() }
)
