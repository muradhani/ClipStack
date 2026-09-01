package com.example.clipstack

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.clipstack.core.media.PixabayVideoSource
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Verifies the Pixabay response mapping against the payload shape documented at
 * https://pixabay.com/api/docs/ so a schema change surfaces as a test failure
 * rather than an empty library.
 */
@RunWith(AndroidJUnit4::class)
class PixabayVideoSourceTest {

    private val source = PixabayVideoSource(apiKey = "test-key")

    private val sampleResponse = """
        {
          "total": 42,
          "totalHits": 42,
          "hits": [
            {
              "id": 125,
              "pageURL": "https://pixabay.com/videos/id-125/",
              "type": "film",
              "tags": "flowers, yellow, blossom",
              "duration": 12,
              "videos": {
                "large": {
                  "url": "https://cdn.pixabay.com/video/2015/08/08/125_large.mp4",
                  "width": 1920, "height": 1080, "size": 6615235,
                  "thumbnail": "https://cdn.pixabay.com/video/2015/08/08/125_large.jpg"
                },
                "medium": {
                  "url": "https://cdn.pixabay.com/video/2015/08/08/125_medium.mp4",
                  "width": 1280, "height": 720, "size": 3562083,
                  "thumbnail": "https://cdn.pixabay.com/video/2015/08/08/125_medium.jpg"
                }
              },
              "user": "Coverr-Free-Footage"
            }
          ]
        }
    """.trimIndent()

    @Test
    fun mapsHitsOntoGameplayClips() {
        val clips = source.parseHits(sampleResponse, category = "Gaming")

        assertEquals(1, clips.size)
        val clip = clips.single()
        assertEquals("pixabay-125", clip.id)
        assertEquals("Flowers", clip.title)
        assertEquals("Gaming", clip.category)
        assertEquals("https://cdn.pixabay.com/video/2015/08/08/125_large.mp4", clip.videoUrl)
        assertEquals("https://cdn.pixabay.com/video/2015/08/08/125_large.jpg", clip.thumbnailUrl)
        assertEquals(12_000L, clip.durationMs)
        assertEquals(1920, clip.width)
        assertEquals(1080, clip.height)
        assertEquals(6_615_235L, clip.sizeBytes)
        assertEquals("Coverr-Free-Footage on Pixabay", clip.credit)
        assertEquals("Pixabay Content License", clip.license)
        assertEquals("pixabay-125.mp4", clip.fileName)
    }

    @Test
    fun fallsBackToSmallerVariantWhenLargeIsMissing() {
        val withoutLarge = sampleResponse.replace("\"large\"", "\"unused\"")

        val clip = source.parseHits(withoutLarge, category = "Gaming").single()

        assertEquals("https://cdn.pixabay.com/video/2015/08/08/125_medium.mp4", clip.videoUrl)
        assertEquals(1280, clip.width)
    }

    @Test
    fun skipsHitsWithoutUsableVideo() {
        val broken = """{"hits":[{"id":1,"tags":"x","videos":{}},{"id":0,"videos":{}}]}"""

        assertTrue(source.parseHits(broken, category = "Gaming").isEmpty())
    }

    @Test
    fun emptyResponseYieldsNoClips() {
        assertTrue(source.parseHits("""{"total":0,"hits":[]}""", "Gaming").isEmpty())
    }

    @Test
    fun searchIsDisabledWithoutApiKey() = runBlocking {
        val unconfigured = PixabayVideoSource(apiKey = "")

        assertFalse(unconfigured.isConfigured)
        assertTrue(unconfigured.search("gameplay").isEmpty())
    }

    @Test
    fun presetsAvoidTrademarkedGameTitles() {
        val banned = listOf("gta", "grand theft", "minecraft", "subway surfers", "fortnite")

        PixabayVideoSource.PRESETS.forEach { (label, query) ->
            val haystack = "$label $query".lowercase()
            banned.forEach { term ->
                assertFalse("Preset '$label' references '$term'", haystack.contains(term))
            }
        }
    }

    /**
     * Pixabay's API terms state "requests must be cached for 24 hours", so a
     * repeat search must be served from disk instead of hitting the network.
     */
    @Test
    fun repeatSearchIsServedFromCache(): Unit = runBlocking {
        val cacheDir = File(
            InstrumentationRegistry.getInstrumentation().targetContext.cacheDir,
            "pixabay-cache-test"
        )
        cacheDir.deleteRecursively()
        cacheDir.mkdirs()

        // A key that cannot authenticate: any network call returns no clips.
        val cached = PixabayVideoSource(apiKey = "unusable-key", cacheDir = cacheDir)
        val warm = cached.search(query = "parkour running", category = "Parkour")
        assertTrue("Unauthenticated search should yield nothing", warm.isEmpty())

        // Seed the cache the way a successful call would have.
        val key = "parkour running|30|1".hashCode().toUInt().toString(16)
        File(cacheDir, "pixabay_$key.json").writeText(sampleResponse)

        val fromCache = cached.search(query = "parkour running", category = "Parkour")
        assertEquals("Cached response should be reused", 1, fromCache.size)
        assertEquals("pixabay-125", fromCache.single().id)

        cacheDir.deleteRecursively()
    }
}
