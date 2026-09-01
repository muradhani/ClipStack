package com.example.clipstack.feature.export

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Exports are full-size videos written to the cache directory, and nothing else
 * deletes them. These cover the retention policy that keeps that bounded.
 */
class ExportCachePruningTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun export(name: String, ageMillis: Long): File =
        File(temp.root, name).apply {
            writeText("video")
            setLastModified(System.currentTimeMillis() - ageMillis)
        }

    @Test
    fun `keeps the newest exports and deletes the rest`() {
        val newest = export("ClipStack_5.mp4", 1_000)
        val second = export("ClipStack_4.mp4", 2_000)
        val third = export("ClipStack_3.mp4", 3_000)
        val stale = export("ClipStack_2.mp4", 4_000)
        val stalest = export("ClipStack_1.mp4", 5_000)

        ExportViewModel.pruneExportCache(temp.root, keep = 3)

        assertTrue("newest export must survive", newest.exists())
        assertTrue(second.exists())
        assertTrue(third.exists())
        assertTrue("oldest export should be pruned", !stale.exists())
        assertTrue("oldest export should be pruned", !stalest.exists())
    }

    @Test
    fun `does nothing when under the limit`() {
        val a = export("ClipStack_1.mp4", 1_000)
        val b = export("ClipStack_2.mp4", 2_000)

        ExportViewModel.pruneExportCache(temp.root, keep = 3)

        assertTrue(a.exists())
        assertTrue(b.exists())
    }

    @Test
    fun `leaves non-video files alone`() {
        export("ClipStack_1.mp4", 1_000)
        export("ClipStack_2.mp4", 2_000)
        export("ClipStack_3.mp4", 3_000)
        export("ClipStack_4.mp4", 4_000)
        val note = File(temp.root, "keep-me.txt").apply { writeText("not an export") }

        ExportViewModel.pruneExportCache(temp.root, keep = 2)

        assertTrue("unrelated files must not be deleted", note.exists())
        assertEquals(2, temp.root.listFiles { f -> f.extension == "mp4" }!!.size)
    }

    @Test
    fun `tolerates a missing directory`() {
        val missing = File(temp.root, "does-not-exist")

        ExportViewModel.pruneExportCache(missing, keep = 3)

        assertTrue("must not create the directory or throw", !missing.exists())
    }
}
