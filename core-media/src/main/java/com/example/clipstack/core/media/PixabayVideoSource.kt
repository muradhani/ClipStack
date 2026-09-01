package com.example.clipstack.core.media

import android.util.Log
import com.example.clipstack.domain.GameplayClip
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Searches Pixabay for royalty-free background footage.
 *
 * Pixabay's Content License allows commercial use without attribution, and their
 * API terms explicitly permit embedding the returned videos in an application
 * ("Videos may be embedded directly in your applications"), while recommending
 * that they be stored locally - which is what [GameplayLibraryRepository] does.
 *
 * The API terms do require showing users where the results come from, so the UI
 * must display the Pixabay credit that each [GameplayClip] carries.
 *
 * Docs: https://pixabay.com/api/docs/   Licence: https://pixabay.com/service/license-summary/
 */
class PixabayVideoSource(
    private val apiKey: String = BuildConfig.PIXABAY_API_KEY,
    private val cacheDir: File? = null
) {

    val isConfigured: Boolean get() = apiKey.isNotBlank()

    /**
     * Runs a video search and maps the hits onto [GameplayClip]s.
     *
     * Responses are cached on disk for 24h, which Pixabay's API terms require
     * ("requests must be cached for 24 hours").
     *
     * @param category label applied to the results, used by the UI for grouping.
     */
    suspend fun search(
        query: String,
        category: String = query.replaceFirstChar { it.uppercase() },
        perPage: Int = DEFAULT_PER_PAGE,
        page: Int = 1
    ): List<GameplayClip> = withContext(Dispatchers.IO) {
        if (!isConfigured) return@withContext emptyList()

        val pageSize = perPage.coerceIn(3, 200)
        val pageIndex = page.coerceAtLeast(1)

        cachedResponse(query, pageSize, pageIndex)?.let { cached ->
            runCatching { parseHits(cached, category) }
                .getOrNull()
                ?.takeIf { it.isNotEmpty() }
                ?.let { return@withContext it }
        }

        val url = buildString {
            append("https://pixabay.com/api/videos/")
            append("?key=").append(apiKey.encoded())
            append("&q=").append(query.encoded())
            append("&per_page=").append(pageSize)
            append("&page=").append(pageIndex)
            append("&safesearch=true")
            append("&order=popular")
        }

        val body = try {
            request(url)
        } catch (error: Exception) {
            Log.w(TAG, "Pixabay search failed for '$query'", error)
            return@withContext emptyList()
        }

        try {
            val clips = parseHits(body, category)
            if (clips.isNotEmpty()) writeCache(query, pageSize, pageIndex, body)
            clips
        } catch (error: Exception) {
            Log.w(TAG, "Could not parse Pixabay response", error)
            emptyList()
        }
    }

    private fun cacheFile(query: String, perPage: Int, page: Int): File? {
        val dir = cacheDir ?: return null
        val key = "$query|$perPage|$page".hashCode().toUInt().toString(16)
        return File(dir, "pixabay_$key.json")
    }

    private fun cachedResponse(query: String, perPage: Int, page: Int): String? {
        val file = cacheFile(query, perPage, page) ?: return null
        if (!file.exists()) return null
        if (System.currentTimeMillis() - file.lastModified() > CACHE_TTL_MS) return null
        return runCatching { file.readText() }.getOrNull()
    }

    private fun writeCache(query: String, perPage: Int, page: Int, body: String) {
        val file = cacheFile(query, perPage, page) ?: return
        runCatching {
            file.parentFile?.mkdirs()
            file.writeText(body)
        }
    }

    /** Maps a raw Pixabay video-search payload onto [GameplayClip]s. Pure; exposed for tests. */
    fun parseHits(body: String, category: String): List<GameplayClip> {
        val hits = JSONObject(body).optJSONArray("hits") ?: return emptyList()
        return (0 until hits.length()).mapNotNull { index ->
            val hit = hits.optJSONObject(index) ?: return@mapNotNull null
            val variants = hit.optJSONObject("videos") ?: return@mapNotNull null

            // Prefer the largest variant that is still reasonable to download.
            val variant = PREFERRED_VARIANTS
                .asSequence()
                .mapNotNull { variants.optJSONObject(it) }
                .firstOrNull { it.optString("url").isNotBlank() }
                ?: return@mapNotNull null

            val videoUrl = variant.optString("url").takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val id = hit.optLong("id").takeIf { it > 0 } ?: return@mapNotNull null

            GameplayClip(
                id = "pixabay-$id",
                title = hit.optString("tags").toTitle(),
                category = category,
                videoUrl = videoUrl,
                thumbnailUrl = variant.optString("thumbnail").takeIf { it.isNotBlank() },
                durationMs = hit.optLong("duration", 0L) * 1000L,
                width = variant.optInt("width", 0),
                height = variant.optInt("height", 0),
                sizeBytes = variant.optLong("size", 0L),
                credit = hit.optString("user").takeIf { it.isNotBlank() }
                    ?.let { "$it on Pixabay" } ?: "Pixabay",
                license = "Pixabay Content License"
            )
        }
    }

    private fun request(url: String): String {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            instanceFollowRedirects = true
            // Pixabay rejects requests without a User-Agent.
            setRequestProperty("User-Agent", "ClipStack/1.0")
        }
        try {
            if (connection.responseCode !in 200..299) {
                val detail = connection.errorStream?.bufferedReader()?.use { it.readText() }
                error("Pixabay returned ${connection.responseCode}: ${detail.orEmpty()}")
            }
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private fun String.encoded(): String = URLEncoder.encode(this, "UTF-8")

    private fun String.toTitle(): String {
        val first = split(",").firstOrNull()?.trim().orEmpty()
        return first.takeIf { it.isNotBlank() }
            ?.replaceFirstChar { it.uppercase() }
            ?: "Background clip"
    }

    companion object {
        private const val TAG = "PixabaySource"
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 20_000
        private const val DEFAULT_PER_PAGE = 30

        /** Pixabay's API terms require responses to be cached for 24 hours. */
        private const val CACHE_TTL_MS = 24 * 60 * 60 * 1000L

        /** Largest first; "large" is typically 1920x1080 and a few MB. */
        private val PREFERRED_VARIANTS = listOf("large", "medium", "small", "tiny")

        /**
         * Search presets surfaced as category chips.
         *
         * These are tuned to what Pixabay's catalogue actually holds in volume:
         * "satisfying"-genre and abstract loops. Literal gameplay queries such as
         * "video game" or "parkour" were removed because they return footage of
         * people holding controllers rather than a usable gameplay screen.
         *
         * Pixabay hosts no licensed GTA/Minecraft/Subway Surfers footage, and no
         * free source legally may. For genuine gameplay, record an open-source
         * game you are allowed to redistribute (Luanti, SuperTuxKart) and add it
         * to `gameplay_catalog.json`, or let users pick their own via Gallery.
         */
        val PRESETS: List<Pair<String, String>> = listOf(
            "Satisfying" to "satisfying loop",
            "Paint & Ink" to "ink water paint mixing",
            "Kinetic Sand" to "kinetic sand cutting",
            "Driving POV" to "driving pov road",
            "Neon" to "neon abstract loop",
            "Particles" to "particle motion background",
            "Nature" to "aerial nature drone"
        )
    }
}
