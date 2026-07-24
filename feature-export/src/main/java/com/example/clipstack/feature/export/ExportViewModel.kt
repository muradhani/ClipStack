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
import com.example.clipstack.core.export.ExportTask
import com.example.clipstack.core.renderer.CompositionEngine
import com.example.clipstack.core.renderer.VideoEngine
import com.example.clipstack.data.SettingsRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File

class ExportViewModel(
    private val application: Application,
    private val videoEngine: VideoEngine,
    private val settingsRepository: SettingsRepository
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

        val engine = videoEngine as? CompositionEngine
        if (engine == null) {
            _state.value = ExportState.Error("Rendering engine unavailable")
            return
        }

        val mainUri = engine.getMainVideoUri()
        if (mainUri == null) {
            _state.value = ExportState.Error("No video loaded")
            return
        }

        val (width, height) = run {
            val (aw, ah) = engine.getOutputAspectRatio()
            val ratio = aw / ah
            val longestEdge = if (resolution == "720p") 1280 else 1920
            if (ratio <= 1f) {
                // Portrait or square: height is longest
                val h = longestEdge
                val w = (h * ratio).toInt().let { it - it % 2 } // ensure even
                w to h
            } else {
                // Landscape: width is longest
                val w = longestEdge
                val h = (w / ratio).toInt().let { it - it % 2 }
                w to h
            }
        }

        val bitRate = when (quality) {
            "Good" -> BITRATE_GOOD
            "Ultra" -> BITRATE_ULTRA
            else -> BITRATE_BEST
        }

        val timeline = engine.getTimeline()
        val (trimStart, trimEnd) = engine.getTrimRange()

        val outputDir = File(application.cacheDir, EXPORT_CACHE_DIR).apply { mkdirs() }
        val outputFile = File(outputDir, "ClipStack_${System.currentTimeMillis()}.mp4")

        _state.value = ExportState.Exporting(0f)

        exportJob = viewModelScope.launch {
            try {
                val hwAccel = settingsRepository.isHardwareAcceleration.first()
                val config = ExportTask.ExportConfig(
                    width = width,
                    height = height,
                    fps = fps,
                    bitRate = bitRate,
                    mainVideoUri = mainUri,
                    gameplayVideoUri = timeline.gameplayVideo?.uri,
                    layout = timeline.layout,
                    subtitles = timeline.subtitles,
                    trimStartFrac = trimStart,
                    trimEndFrac = trimEnd,
                    useHardwareAcceleration = hwAccel
                )
                val task = ExportTask(application, config, outputFile.absolutePath)
                task.execute { progress ->
                    _state.value = ExportState.Exporting(progress)
                }
                _state.value = ExportState.Done(outputFile.absolutePath)
            } catch (e: Exception) {
                Log.e(TAG, "Export failed", e)
                _state.value = ExportState.Error(e.message ?: "Export failed")
            }
        }
    }

    /** Copy the exported file into the device gallery via MediaStore. */
    fun saveToGallery(): Boolean {
        val filePath = (_state.value as? ExportState.Done)?.filePath ?: return false
        val sourceFile = File(filePath)
        if (!sourceFile.exists()) return false

        return try {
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
                true
            } else {
                val moviesDir = Environment.getExternalStoragePublicDirectory(
                    Environment.DIRECTORY_MOVIES
                )
                val destDir = File(moviesDir, "ClipStack").apply { mkdirs() }
                val destFile = File(destDir, sourceFile.name)
                sourceFile.copyTo(destFile, overwrite = true)
                true
            }
        } catch (e: Exception) {
            Log.e(TAG, "Save to gallery failed", e)
            false
        }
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

    fun cancelExport() {
        exportJob?.cancel()
        exportJob = null
        _state.value = ExportState.Idle
    }

    fun reset() {
        _state.value = ExportState.Idle
    }

    companion object {
        private const val TAG = "ExportViewModel"
        private const val BITRATE_GOOD = 5_000_000
        private const val BITRATE_BEST = 10_000_000
        private const val BITRATE_ULTRA = 20_000_000
        private const val EXPORT_CACHE_DIR = "exports"
    }
}
