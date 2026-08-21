package com.example.clipstack.feature.export

import android.app.Application
import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.clipstack.core.export.TransformerExportTask
import com.example.clipstack.core.renderer.EditorEngine
import com.example.clipstack.data.BillingManager
import com.example.clipstack.data.SettingsRepository
import com.example.clipstack.domain.ExportConfig
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File
import kotlin.coroutines.cancellation.CancellationException

class ExportViewModel(
    private val application: Application,
    private val videoEngine: EditorEngine,
    private val settingsRepository: SettingsRepository,
    private val billingManager: BillingManager
) : AndroidViewModel(application) {

    sealed class ExportState {
        data object Idle : ExportState()
        data class Exporting(val progress: Float) : ExportState()
        data class Done(val filePath: String) : ExportState()
        data class Error(val message: String) : ExportState()
    }

    private val _state = MutableStateFlow<ExportState>(ExportState.Idle)
    val state: StateFlow<ExportState> = _state.asStateFlow()

    private var exportJob: Job? = null

    fun startExport(resolution: String, fps: Int, quality: String) {
        if (_state.value is ExportState.Exporting) return

        val handler = CoroutineExceptionHandler { _, e ->
            if (e !is CancellationException) {
                Log.e(TAG, "Export failed", e)
                _state.value = ExportState.Error(e.message ?: "Export failed")
            }
            exportJob = null
        }

        exportJob = viewModelScope.launch(handler) {
            val isPro = settingsRepository.isProUser.first()
            if (!isPro && (resolution == "1080p" || fps == 60)) {
                _state.value = ExportState.Error("1080p/60fps is a Pro feature")
                return@launch
            }

            val mainUri = videoEngine.getMainVideoUri()
            if (mainUri == null) {
                _state.value = ExportState.Error("No video loaded")
                return@launch
            }

            val (width, height) = run {
                val (aw, ah) = videoEngine.getOutputAspectRatio()
                val ratio = aw / ah
                val longestEdge = if (resolution == "720p") 1280 else 1920
                if (ratio <= 1f) {
                    val h = longestEdge
                    val w = (h * ratio).toInt().let { it - it % 2 }
                    w to h
                } else {
                    val w = longestEdge
                    val h = (w / ratio).toInt().let { it - it % 2 }
                    w to h
                }
            }

            val bitRate = calculateBitrate(quality, resolution, fps)
            val timeline = videoEngine.getTimeline()
            val (trimStart, trimEnd) = videoEngine.getMainTrimRange()
            val outputDir = File(application.cacheDir, EXPORT_CACHE_DIR).apply { mkdirs() }
            val outputFile = File(outputDir, "ClipStack_${System.currentTimeMillis()}.mp4")

            _state.value = ExportState.Exporting(0f)

            val hwAccel = settingsRepository.isHardwareAcceleration.first()
            val config = ExportConfig(
                width = width,
                height = height,
                fps = fps,
                bitRate = bitRate,
                timeline = timeline,
                mainVideoUri = mainUri,
                musicUri = videoEngine.getBackgroundMusicUri(),
                mainVolume = 1.0f,
                gameplayVolume = 1.0f,
                musicVolume = videoEngine.getBackgroundMusicVolume(),
                trimStartFrac = trimStart,
                trimEndFrac = trimEnd,
                useHardwareAcceleration = hwAccel,
                isPro = isPro
            )
            val task = TransformerExportTask(application, config, outputFile.absolutePath)
            task.execute { progress ->
                _state.value = ExportState.Exporting(progress)
            }
            _state.value = ExportState.Done(outputFile.absolutePath)
            exportJob = null
        }
    }

    /** Copy the exported file into the device gallery via MediaStore. */
    fun saveToGallery(): Boolean = runCatching {
        val filePath = (_state.value as? ExportState.Done)?.filePath ?: return false
        val sourceFile = File(filePath)
        if (!sourceFile.exists()) return false

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, sourceFile.name)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(
                    MediaStore.Video.Media.RELATIVE_PATH,
                    Environment.DIRECTORY_MOVIES + "/ClipStack"
                )
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val resolver = application.contentResolver
            val uri = resolver.insert(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values
            ) ?: return false

            resolver.openOutputStream(uri)?.use { out ->
                sourceFile.inputStream().use { it.copyTo(out) }
            }
            values.clear()
            values.put(MediaStore.Video.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        } else {
            val moviesDir = Environment.getExternalStoragePublicDirectory(
                Environment.DIRECTORY_MOVIES
            )
            val destDir = File(moviesDir, "ClipStack").apply { mkdirs() }
            val destFile = File(destDir, sourceFile.name)
            sourceFile.copyTo(destFile, overwrite = true)
        }
        true
    }.getOrElse { e ->
        Log.e(TAG, "Save to gallery failed", e)
        false
    }

    /** Return a share Intent for the exported file. */
    fun createShareIntent(): Intent? {
        val filePath = (_state.value as? ExportState.Done)?.filePath ?: return null
        val file = File(filePath)
        if (!file.exists()) return null

        val uri: Uri = FileProvider.getUriForFile(
            application,
            "${application.packageName}.fileprovider",
            file
        )

        return Intent(Intent.ACTION_SEND).apply {
            type = "video/mp4"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    /** Specific Intent for Instagram Reels. */
    fun createInstagramReelsIntent(): Intent? {
        val filePath = (_state.value as? ExportState.Done)?.filePath ?: return null
        val file = File(filePath)
        val uri = FileProvider.getUriForFile(application, "${application.packageName}.fileprovider", file)

        return Intent("com.instagram.share.ADD_TO_REEL").apply {
            type = "video/mp4"
            putExtra(Intent.EXTRA_STREAM, uri)
            setPackage("com.instagram.android")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    /** Specific Intent for TikTok. */
    fun createTikTokIntent(): Intent? {
        val filePath = (_state.value as? ExportState.Done)?.filePath ?: return null
        val file = File(filePath)
        val uri = FileProvider.getUriForFile(application, "${application.packageName}.fileprovider", file)

        return Intent(Intent.ACTION_SEND).apply {
            type = "video/mp4"
            putExtra(Intent.EXTRA_STREAM, uri)
            setPackage("com.zhiliaoapp.musically")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun purchasePro(activity: android.app.Activity) {
        billingManager.purchasePro(activity)
    }

    fun cancelExport() {
        val job = exportJob
        exportJob = null
        viewModelScope.launch {
            job?.cancelAndJoin()
            _state.value = ExportState.Idle
        }
    }

    fun reset() {
        _state.value = ExportState.Idle
    }

    companion object {
        private const val TAG = "ExportViewModel"
        private const val EXPORT_CACHE_DIR = "exports"

        // Base bitrates at 1080p@30fps — scaled by resolution and frame rate
        private const val BASE_BITRATE_GOOD = 5_000_000
        private const val BASE_BITRATE_BEST = 10_000_000
        private const val BASE_BITRATE_ULTRA = 20_000_000

        /**
         * Calculates the effective bitrate scaled by resolution and frame rate.
         * Base rates are calibrated for 1080p@30fps.
         */
        fun calculateBitrate(quality: String, resolution: String, fps: Int): Int {
            val baseBitrate = when (quality) {
                "Good" -> BASE_BITRATE_GOOD
                "Ultra" -> BASE_BITRATE_ULTRA
                else -> BASE_BITRATE_BEST
            }
            val resolutionScale = if (resolution == "720p") 0.56f else 1.0f // 720p has ~56% the pixels of 1080p
            val fpsScale = fps / 30f // 60fps needs ~2× the data of 30fps
            return (baseBitrate * resolutionScale * fpsScale.coerceIn(0.5f, 2.5f)).toInt()
        }

        /**
         * Estimates the output file size in bytes for given export parameters.
         */
        fun estimateFileSize(quality: String, resolution: String, fps: Int, durationMs: Long): Long {
            val bitrate = calculateBitrate(quality, resolution, fps)
            val durationSec = if (durationMs > 0) durationMs / 1000.0 else 30.0
            // Add ~5% overhead for container + audio
            return ((bitrate * durationSec / 8) * 1.05).toLong()
        }

        fun formatFileSize(bytes: Long): String = when {
            bytes >= 1_073_741_824 -> "%.1f GB".format(bytes / 1_073_741_824.0)
            bytes >= 1_048_576 -> "%d MB".format(bytes / 1_048_576)
            else -> "%d KB".format(bytes / 1024)
        }
    }
}
