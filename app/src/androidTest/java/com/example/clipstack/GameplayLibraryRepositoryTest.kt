package com.example.clipstack

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.clipstack.core.media.ClipDownload
import com.example.clipstack.core.media.GameplayLibraryRepository
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Exercises the gameplay library end to end: catalog parsing from the bundled
 * asset, a real download, and reuse of the cached file.
 */
@RunWith(AndroidJUnit4::class)
class GameplayLibraryRepositoryTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val repository = GameplayLibraryRepository(context)

    @Before
    fun clearDownloads() {
        File(context.filesDir, "gameplay").deleteRecursively()
        File(context.cacheDir, "gameplay_catalog_cache.json").delete()
    }

    @Test
    fun catalogLoadsFromBundledAsset() = runBlocking {
        val clips = repository.getCatalog()

        assertTrue("Catalog should not be empty", clips.isNotEmpty())
        clips.forEach { clip ->
            assertTrue("Blank id", clip.id.isNotBlank())
            assertTrue("Bad url for ${clip.id}", clip.videoUrl.startsWith("https://"))
            assertTrue("Unsafe file name", clip.fileName.endsWith(".mp4"))
        }
    }

    @Test
    fun downloadProducesPlayableMediaItem() = runBlocking {
        val clip = repository.getCatalog().first()
        assertTrue("Should start undownloaded", !repository.isDownloaded(clip))

        val states = repository.download(clip).toList()
        val failure = states.filterIsInstance<ClipDownload.Failed>().firstOrNull()
        assertTrue("Download failed: ${failure?.message}", failure == null)

        assertTrue(
            "Expected progress updates",
            states.filterIsInstance<ClipDownload.Progress>().isNotEmpty()
        )

        val complete = states.filterIsInstance<ClipDownload.Complete>().single()
        val media = complete.media
        val file = File(requireNotNull(media.uri.path))

        assertTrue("Downloaded file missing", file.exists())
        assertEquals("Wrong byte count", clip.sizeBytes, file.length())
        assertTrue("No duration resolved", media.durationMs > 0)
        assertTrue("No dimensions resolved", media.width > 0 && media.height > 0)
        assertTrue("Partial file left behind", !File("${file.absolutePath}.part").exists())
    }

    @Test
    fun downloadedClipIsReusedWithoutRefetching() = runBlocking {
        val clip = repository.getCatalog().first()
        repository.download(clip).toList()

        assertTrue("Clip should be cached", repository.isDownloaded(clip))
        assertNotNull(repository.downloadedFile(clip))
        assertTrue("Cache size not reported", repository.cacheSizeBytes() > 0)

        val states = repository.download(clip).toList()
        assertEquals("Cached clip should resolve immediately", 1, states.size)
        assertTrue(states.single() is ClipDownload.Complete)
    }
}
