package com.example.clipstack.feature.export

import android.app.Application
import android.content.ContentValues
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.clipstack.core.export.HEVC_BITRATE_SCALE
import com.example.clipstack.core.export.effectiveBitrate
import com.example.clipstack.core.export.hasHevcEncoder
import com.example.clipstack.core.renderer.EditorEngine
import com.example.clipstack.data.BillingManager
import com.example.clipstack.data.SettingsRepository
import com.example.clipstack.domain.ExportConfig
import com.example.clipstack.domain.editor.TrackType
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.cancellation.CancellationException

class ExportViewModel(
    private val application: Application,
    private val videoEngine: EditorEngine,
    private val settingsRepository: SettingsRepository,
    private val billingManager: BillingManager
) : AndroidViewModel(application) {

    /**
     * Export state is owned by [ExportController] so it survives this ViewModel:
     * the work runs in [ExportService] and keeps going while the app is
     * backgrounded.
     */
    val state: StateFlow<ExportState> = ExportController.state

    fun startExport(resolution: String, fps: Int, quality: String, useHevc: Boolean = false) {
        // Claim the slot synchronously — building the config below suspends on
        // DataStore, and a second tap in that window must not start a second export.
        if (!ExportController.beginSetup()) return

        val handler = CoroutineExceptionHandler { _, e ->
            Log.e(TAG, "Export setup failed", e)
            ExportController.publishError(e.message ?: "Export failed")
        }

        viewModelScope.launch(handler) {
            try {
                buildAndSubmit(resolution, fps, quality, useHevc)
            } catch (cancellation: CancellationException) {
                // The handler is never invoked for cancellation, so release the
                // claim here — otherwise the process-wide controller stays in
                // Exporting and blocks every later export.
                ExportController.clearIfStranded()
                throw cancellation
            }
        }
    }

    private suspend fun buildAndSubmit(resolution: String, fps: Int, quality: String, useHevc: Boolean) {
        val isPro = settingsRepository.isProUser.first()
        if (!isPro && (resolution == "1080p" || fps == 60)) {
            ExportController.publishError("1080p/60fps is a Pro feature")
            return
        }

        val mainUri = videoEngine.getMainVideoUri()
        if (mainUri == null) {
            ExportController.publishError("No video loaded")
            return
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
        val gameplayRange = videoEngine.getTrackRangeFraction(TrackType.GAME)
        val subtitleRange = videoEngine.getTrackRangeFraction(TrackType.SUB)
        val outputDir = File(application.cacheDir, EXPORT_CACHE_DIR).apply { mkdirs() }
        // Exports are full-size videos and nothing else ever deletes them, so a
        // few dozen runs would silently consume gigabytes of the cache quota.
        withContext(Dispatchers.IO) { pruneExportCache(outputDir) }
        val outputFile = File(outputDir, "ClipStack_${System.currentTimeMillis()}.mp4")

        val hwAccel = settingsRepository.isHardwareAcceleration.first()
        val config = ExportConfig(
            width = width,
            height = height,
            fps = fps,
            bitRate = bitRate,
            timeline = timeline,
            mainVideoUri = mainUri,
            musicUri = videoEngine.getBackgroundMusicUri(),
            mainVolume = videoEngine.getVolume(),
            // Muted to match the preview, which hard-mutes the gameplay track in
            // every layout (CompositionEngine.prepareRenderers passes
            // isMaster = false, and ClipRenderer sets volume = 0f for it).
            // Exporting it at 1.0f meant the finished video had gameplay audio
            // the user never heard while editing.
            gameplayVolume = 0f,
            musicVolume = videoEngine.getBackgroundMusicVolume(),
            trimStartFrac = trimStart,
            trimEndFrac = trimEnd,
            gameplayStartFrac = gameplayRange.first,
            gameplayEndFrac = gameplayRange.second,
            subtitleStartFrac = subtitleRange.first,
            subtitleEndFrac = subtitleRange.second,
            useHardwareAcceleration = hwAccel,
            useHevc = useHevc,
            isPro = isPro
        )

        ExportController.submit(
            ExportController.Request(config, outputFile.absolutePath)
        )
        // Starting a foreground service can be rejected outright (e.g. the
        // app was backgrounded first). Surface it instead of leaving the UI
        // stuck at 0%.
        runCatching { ExportService.start(application) }
            .onFailure { error ->
                Log.e(TAG, "Could not start export service", error)
                ExportController.publishError("Could not start export")
            }
    }

    /** Whether this device can encode HEVC (the codec option is hidden when it can't). */
    fun isHevcSupported(): Boolean = runCatching { hasHevcEncoder() }.getOrDefault(false)

    /**
     * Frame rate of the main video, or 0 when it can't be read. Used to tell the user
     * that a 60 fps export of a 30 fps clip is not actually smoother.
     */
    suspend fun probeSourceFps(): Float {
        val uri = videoEngine.getMainVideoUri() ?: return 0f
        return withContext(Dispatchers.IO) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(application, uri)
                val durationMs = retriever
                    .extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                val frames = retriever
                    .extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)?.toLongOrNull() ?: 0L
                if (durationMs > 0 && frames > 0) frames * 1000f / durationMs else 0f
            } catch (e: Exception) {
                Log.w(TAG, "Could not probe source fps", e)
                0f
            } finally {
                retriever.release()
            }
        }
    }

    /**
     * Copies the exported file into the device gallery via MediaStore.
     * Runs off the main thread — the copy can be hundreds of megabytes.
     */
    fun saveToGallery(onResult: (Boolean) -> Unit) {
        val filePath = (state.value as? ExportState.Done)?.filePath
        if (filePath == null) {
            onResult(false)
            return
        }
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) { copyToGallery(filePath) }
            onResult(saved)
        }
    }

    private fun copyToGallery(filePath: String): Boolean = runCatching {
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

            val out = resolver.openOutputStream(uri)
            if (out == null) {
                resolver.delete(uri, null, null)
                return false
            }
            out.use { sourceFile.inputStream().use { input -> input.copyTo(it) } }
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
        val filePath = (state.value as? ExportState.Done)?.filePath ?: return null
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

    private fun exportedFileUri(): Uri? {
        val filePath = (state.value as? ExportState.Done)?.filePath ?: return null
        val file = File(filePath)
        if (!file.exists()) return null
        return FileProvider.getUriForFile(application, "${application.packageName}.fileprovider", file)
    }

    private fun isInstalled(packageName: String): Boolean = runCatching {
        application.packageManager.getPackageInfo(packageName, 0)
    }.isSuccess

    /**
     * Intent that targets the first installed app out of [packages], or a plain share
     * intent (for a chooser) when none is installed, so the button never dead-ends.
     */
    private fun socialIntent(packages: List<String>, action: String = Intent.ACTION_SEND): SocialIntent? {
        val uri = exportedFileUri() ?: return null
        val target = packages.firstOrNull(::isInstalled)
        val intent = Intent(action).apply {
            type = "video/mp4"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (target != null) setPackage(target)
        }
        return SocialIntent(intent, target)
    }

    /** Intent for Instagram Reels; falls back to the generic share sheet. */
    fun createInstagramReelsIntent(): SocialIntent? {
        val installed = INSTAGRAM_PACKAGES.firstOrNull(::isInstalled)
        return if (installed != null) {
            socialIntent(listOf(installed), "com.instagram.share.ADD_TO_REEL")
        } else {
            socialIntent(emptyList())
        }
    }

    /** Intent for TikTok (global and regional builds); falls back to the generic share sheet. */
    fun createTikTokIntent(): SocialIntent? = socialIntent(TIKTOK_PACKAGES)

    fun purchasePro(activity: android.app.Activity) {
        billingManager.purchasePro(activity)
    }

    fun cancelExport() {
        ExportService.cancel(application)
    }

    fun reset() {
        ExportController.reset()
    }

    /** [targetPackage] is null when the app isn't installed and [intent] is a generic share. */
    class SocialIntent(val intent: Intent, val targetPackage: String?)

    companion object {
        private const val TAG = "ExportViewModel"
        private val INSTAGRAM_PACKAGES = listOf("com.instagram.android")
        private val TIKTOK_PACKAGES = listOf(
            "com.zhiliaoapp.musically", // TikTok (global)
            "com.ss.android.ugc.trill", // TikTok (Asia)
            "com.ss.android.ugc.aweme"  // Douyin
        )
        private const val EXPORT_CACHE_DIR = "exports"

        /** How many previous exports to keep on disk before the oldest are dropped. */
        private const val MAX_CACHED_EXPORTS = 3

        /**
         * Deletes all but the [MAX_CACHED_EXPORTS] newest exports.
         *
         * The most recent ones are kept so the Done screen's Save/Share actions
         * still work after the user starts another export.
         */
        internal fun pruneExportCache(dir: File, keep: Int = MAX_CACHED_EXPORTS) {
            val files = dir.listFiles { f -> f.isFile && f.extension == "mp4" } ?: return
            if (files.size <= keep) return
            files.sortedByDescending { it.lastModified() }
                .drop(keep)
                .forEach { stale -> runCatching { stale.delete() } }
        }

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
        fun estimateFileSize(
            quality: String,
            resolution: String,
            fps: Int,
            durationMs: Long,
            sourceFps: Float = 0f,
            useHevc: Boolean = false
        ): Long {
            // Mirror what the exporter really does: scale for a slower source, then for HEVC.
            var bitrate = effectiveBitrate(calculateBitrate(quality, resolution, fps), fps, sourceFps)
            if (useHevc) bitrate = (bitrate * HEVC_BITRATE_SCALE).toInt()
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
