package com.example.clipstack.core.media

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import com.example.clipstack.domain.GameplayClip
import com.example.clipstack.domain.MediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.coroutineContext

/** Progress reported while a library clip is being fetched. */
sealed interface ClipDownload {
    data class Progress(
        val downloadedBytes: Long,
        val totalBytes: Long
    ) : ClipDownload {
        /** -1 when the server does not advertise a content length. */
        val percent: Int
            get() = if (totalBytes > 0) ((downloadedBytes * 100) / totalBytes).toInt() else -1
    }

    data class Complete(val media: MediaItem) : ClipDownload
    data class Failed(val message: String) : ClipDownload
}

/**
 * Serves the catalog of ready-made gameplay/background clips and downloads them
 * into app-private storage so they can be used exactly like a gallery pick.
 *
 * Two sources feed the library:
 *  - [PixabayVideoSource], a searchable online provider (needs a free API key)
 *  - a JSON catalog you curate yourself, resolved as:
 *      1. [catalogUrl] over the network (so the library can grow without an app update)
 *      2. the last successfully fetched catalog, cached on disk
 *      3. the `gameplay_catalog.json` bundled in assets
 */
class GameplayLibraryRepository(
    private val context: Context,
    private val catalogUrl: String? = DEFAULT_CATALOG_URL,
    private val onlineSource: PixabayVideoSource = PixabayVideoSource(
        cacheDir = File(context.cacheDir, SEARCH_CACHE_DIR)
    )
) {

    /** True when an API key is configured and the searchable online library is available. */
    val hasOnlineSource: Boolean get() = onlineSource.isConfigured

    /** Search presets to surface as category chips for the online library. */
    val onlinePresets: List<Pair<String, String>> get() = PixabayVideoSource.PRESETS

    /**
     * Searches the online footage provider. Returns an empty list when no key is
     * configured or the request fails, so callers can fall back to [getCatalog].
     */
    suspend fun search(query: String, category: String): List<GameplayClip> =
        onlineSource.search(query = query, category = category)

    private val downloadDir: File
        get() = File(context.filesDir, DOWNLOAD_DIR).also { it.mkdirs() }

    private val cachedCatalogFile: File
        get() = File(context.cacheDir, CACHED_CATALOG)

    suspend fun getCatalog(forceRefresh: Boolean = false): List<GameplayClip> =
        withContext(Dispatchers.IO) {
            if (!catalogUrl.isNullOrBlank() && (forceRefresh || !cachedCatalogFile.isFresh())) {
                val remote = try {
                    readText(URL(catalogUrl))
                } catch (error: Exception) {
                    Log.w(TAG, "Remote catalog fetch failed, falling back", error)
                    null
                }
                val parsed = remote?.let { parseCatalogOrNull(it) }
                if (!parsed.isNullOrEmpty()) {
                    runCatching { cachedCatalogFile.writeText(remote) }
                    return@withContext parsed
                }
            }

            if (cachedCatalogFile.exists()) {
                parseCatalogOrNull(cachedCatalogFile.readText())
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { return@withContext it }
            }

            val bundled = try {
                context.assets.open(BUNDLED_CATALOG).bufferedReader().use { it.readText() }
            } catch (error: Exception) {
                Log.w(TAG, "No bundled gameplay catalog found", error)
                return@withContext emptyList()
            }
            parseCatalogOrNull(bundled).orEmpty()
        }

    /** The already-downloaded file for [clip], or null when it still needs fetching. */
    fun downloadedFile(clip: GameplayClip): File? =
        File(downloadDir, clip.fileName).takeIf { it.exists() && it.length() > 0 }

    fun isDownloaded(clip: GameplayClip): Boolean = downloadedFile(clip) != null

    /** Removes a downloaded clip from local storage. */
    fun delete(clip: GameplayClip): Boolean = File(downloadDir, clip.fileName).delete()

    /** Total bytes currently used by downloaded library clips. */
    fun cacheSizeBytes(): Long = downloadDir.listFiles()?.sumOf { it.length() } ?: 0L

    /**
     * Downloads [clip] if needed and emits progress, ending with [ClipDownload.Complete]
     * carrying a [MediaItem] whose uri points at the local copy.
     */
    fun download(clip: GameplayClip): Flow<ClipDownload> = flow {
        downloadedFile(clip)?.let {
            emit(ClipDownload.Complete(toMediaItem(clip, it)))
            return@flow
        }

        val target = File(downloadDir, clip.fileName)
        val partial = File(downloadDir, "${clip.fileName}.part")
        var connection: HttpURLConnection? = null
        try {
            connection = openConnection(URL(clip.videoUrl))
            if (connection.responseCode !in 200..299) {
                emit(ClipDownload.Failed("Server returned ${connection.responseCode}"))
                return@flow
            }

            val total = connection.contentLengthLong.takeIf { it > 0 } ?: clip.sizeBytes
            var downloaded = 0L
            var lastEmitted = 0L
            emit(ClipDownload.Progress(0L, total))

            partial.outputStream().use { sink ->
                connection.inputStream.use { source ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = source.read(buffer)
                        if (read == -1) break
                        sink.write(buffer, 0, read)
                        downloaded += read
                        if (downloaded - lastEmitted >= PROGRESS_STEP_BYTES) {
                            lastEmitted = downloaded
                            emit(ClipDownload.Progress(downloaded, total))
                        }
                    }
                }
            }

            if (!partial.renameTo(target)) {
                partial.copyTo(target, overwrite = true)
                partial.delete()
            }
            emit(ClipDownload.Complete(toMediaItem(clip, target)))
        } catch (error: Exception) {
            partial.delete()
            if (error is kotlinx.coroutines.CancellationException) throw error
            Log.w(TAG, "Failed to download ${clip.id}", error)
            emit(ClipDownload.Failed(error.message ?: "Download failed"))
        } finally {
            connection?.disconnect()
        }
    }.flowOn(Dispatchers.IO)

    private fun toMediaItem(clip: GameplayClip, file: File): MediaItem {
        var duration = clip.durationMs
        var width = clip.width
        var height = clip.height

        if (duration <= 0L || width <= 0 || height <= 0) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(file.absolutePath)
                duration = retriever
                    .extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull() ?: duration
                width = retriever
                    .extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                    ?.toIntOrNull() ?: width
                height = retriever
                    .extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                    ?.toIntOrNull() ?: height
            } catch (error: Exception) {
                Log.w(TAG, "Could not read metadata for ${clip.id}", error)
            } finally {
                runCatching { retriever.release() }
            }
        }

        return MediaItem(
            uri = Uri.fromFile(file),
            name = clip.title,
            durationMs = duration,
            size = file.length(),
            width = width,
            height = height,
            dateAdded = file.lastModified() / 1000
        )
    }

    private fun parseCatalogOrNull(json: String): List<GameplayClip>? = try {
        val array: JSONArray = if (json.trimStart().startsWith("[")) {
            JSONArray(json)
        } else {
            JSONObject(json).optJSONArray("clips") ?: JSONArray()
        }
        (0 until array.length()).mapNotNull { index ->
            val obj = array.optJSONObject(index) ?: return@mapNotNull null
            val id = obj.optString("id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val url = obj.optString("videoUrl").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            GameplayClip(
                id = id,
                title = obj.optString("title", id),
                category = obj.optString("category", "Gameplay"),
                videoUrl = url,
                thumbnailUrl = obj.optString("thumbnailUrl").takeIf { it.isNotBlank() },
                durationMs = obj.optLong("durationMs", 0L),
                width = obj.optInt("width", 0),
                height = obj.optInt("height", 0),
                sizeBytes = obj.optLong("sizeBytes", 0L),
                credit = obj.optString("credit").takeIf { it.isNotBlank() },
                license = obj.optString("license").takeIf { it.isNotBlank() }
            )
        }
    } catch (error: Exception) {
        Log.w(TAG, "Malformed gameplay catalog", error)
        null
    }

    private fun readText(url: URL): String {
        val connection = openConnection(url)
        try {
            if (connection.responseCode !in 200..299) {
                error("Catalog request failed with ${connection.responseCode}")
            }
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private fun openConnection(url: URL): HttpURLConnection =
        (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            instanceFollowRedirects = true
            setRequestProperty("Accept-Encoding", "identity")
        }

    private fun File.isFresh(): Boolean =
        exists() && System.currentTimeMillis() - lastModified() < CATALOG_TTL_MS

    companion object {
        private const val TAG = "GameplayLibrary"
        private const val DOWNLOAD_DIR = "gameplay"
        private const val SEARCH_CACHE_DIR = "gameplay_search"
        private const val CACHED_CATALOG = "gameplay_catalog_cache.json"
        private const val BUNDLED_CATALOG = "gameplay_catalog.json"
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 30_000
        private const val PROGRESS_STEP_BYTES = 128 * 1024L
        private const val CATALOG_TTL_MS = 6 * 60 * 60 * 1000L

        /**
         * Point this at a JSON file you host yourself (GitHub Releases/Pages,
         * Cloudflare R2, Firebase Storage, S3...). Leave it null to ship only the
         * catalog bundled in `assets/gameplay_catalog.json`.
         */
        val DEFAULT_CATALOG_URL: String? = null
        val push: String? = null
    }
}
