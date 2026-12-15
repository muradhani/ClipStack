package com.example.clipstack.core.export

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import androidx.test.platform.app.InstrumentationRegistry
import com.example.clipstack.domain.ExportConfig
import com.example.clipstack.domain.LayoutType
import com.example.clipstack.domain.Timeline
import com.example.clipstack.domain.VideoClip
import com.google.common.collect.ImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Runs real exports on a device and inspects the pixels of the result, so the
 * layout the exporter produces is checked against what the editor shows.
 */
@UnstableApi
class ExportLayoutInstrumentedTest {

    private lateinit var context: Context
    private lateinit var dir: File

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        dir = File(context.cacheDir, "export-test").apply { deleteRecursively(); mkdirs() }
    }

    @Test
    fun topBottomFillsEachHalfWithoutBlackBars() {
        val out = export(LayoutType.TOP_BOTTOM, 360, 640)
        val frame = frameAt(out, 1_000_000)
        assertEquals(360, frame.width)
        assertEquals(640, frame.height)
        assertRed(frame.getPixel(180, 160))
        assertBlue(frame.getPixel(180, 480))
        // The 16:9 clips are centre-cropped to fill their half, so no black bars remain.
        assertRed(frame.getPixel(180, 20))
        assertRed(frame.getPixel(10, 310))
        assertBlue(frame.getPixel(180, 620))
        assertBlue(frame.getPixel(350, 330))
    }

    @Test
    fun leftRightPlacesMainLeftAndGameplayRight() {
        val out = export(LayoutType.LEFT_RIGHT, 640, 360)
        val frame = frameAt(out, 1_000_000)
        assertRed(frame.getPixel(160, 180))
        assertBlue(frame.getPixel(480, 180))
    }

    @Test
    fun pictureInPictureDrawsGameplayOverMain() {
        val out = export(LayoutType.PICTURE_IN_PICTURE, 360, 640)
        val frame = frameAt(out, 1_000_000)
        assertBlue(frame.getPixel((0.8f * 360).toInt(), (0.8f * 640).toInt()))
        assertRed(frame.getPixel(60, 320))
    }

    @Test
    fun fullScreenIgnoresGameplay() {
        val out = export(LayoutType.FULL_SCREEN, 360, 640)
        val frame = frameAt(out, 1_000_000)
        assertRed(frame.getPixel(180, 320))
        assertBlack(frame.getPixel(180, 20))
        assertTrue("gameplay must not appear", !isBlue(frame.getPixel(180, 600)))
    }

    @Test
    fun gameplayLoopsToCoverTheWholeMainVideo() {
        // The gameplay clip is 1s long, the main clip 2s.
        val out = export(LayoutType.TOP_BOTTOM, 360, 640)
        assertBlue(frameAt(out, 1_700_000).getPixel(180, 480))
    }

    @Test
    fun trimmedExportHasTrimmedDuration() {
        val out = export(LayoutType.TOP_BOTTOM, 360, 640, trimStart = 0.25f, trimEnd = 0.75f)
        val retriever = MediaMetadataRetriever().apply { setDataSource(out.absolutePath) }
        val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong()
        retriever.release()
        assertTrue("duration was $durationMs", durationMs in 900..1_150)
    }

    @Test
    fun gameplayIsHiddenOutsideItsVisibleRange() {
        val out = export(LayoutType.TOP_BOTTOM, 360, 640, gameplayStart = 0.5f, gameplayEnd = 1f)
        assertBlack(frameAt(out, 300_000).getPixel(180, 480))
        assertBlue(frameAt(out, 1_500_000).getPixel(180, 480))
    }

    // --- helpers ---------------------------------------------------------

    private fun export(
        layout: LayoutType,
        width: Int,
        height: Int,
        trimStart: Float = 0f,
        trimEnd: Float = 1f,
        gameplayStart: Float = 0f,
        gameplayEnd: Float = 1f
    ): File {
        val main = makeColorVideo("main", Color.RED, 640, 360, 2_000_000)
        val gameplay = makeColorVideo("gameplay", Color.BLUE, 640, 360, 1_000_000)
        val timeline = Timeline(
            mainVideo = clip("main", main, 2000),
            gameplayVideo = clip("gp", gameplay, 1000),
            layout = layout
        )
        val config = ExportConfig(
            width = width,
            height = height,
            fps = 30,
            bitRate = 4_000_000,
            timeline = timeline,
            mainVideoUri = Uri.fromFile(main),
            mainVolume = 0f,
            gameplayVolume = 0f,
            trimStartFrac = trimStart,
            trimEndFrac = trimEnd,
            gameplayStartFrac = gameplayStart,
            gameplayEndFrac = gameplayEnd,
            // The emulator's goldfish hardware decoder fails on surface output.
            useHardwareAcceleration = false,
            isPro = true
        )
        val out = File(dir, "out_${layout.name}_${System.nanoTime()}.mp4")
        runBlocking(Dispatchers.Default) {
            TransformerExportTask(context, config, out.absolutePath).execute { }
        }
        assertTrue(out.length() > 0)
        return out
    }

    private fun clip(id: String, file: File, durationMs: Long) = VideoClip(
        id = id, uri = Uri.fromFile(file), durationMs = durationMs, width = 640, height = 360
    )

    private fun frameAt(file: File, positionUs: Long): Bitmap {
        val retriever = MediaMetadataRetriever().apply { setDataSource(file.absolutePath) }
        val frame = retriever.getFrameAtTime(positionUs, MediaMetadataRetriever.OPTION_CLOSEST)
        retriever.release()
        return checkNotNull(frame) { "no frame at $positionUs" }
    }

    /** Builds a solid-colour mp4 by exporting a still image. */
    private fun makeColorVideo(name: String, color: Int, w: Int, h: Int, durationUs: Long): File {
        val png = File(dir, "$name.png")
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
        FileOutputStream(png).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val out = File(dir, "$name.mp4")
        val item = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(png)))
            .setDurationUs(durationUs)
            .setFrameRate(30)
            .setEffects(
                Effects(
                    ImmutableList.of(),
                    ImmutableList.of<androidx.media3.common.Effect>(
                        Presentation.createForWidthAndHeight(w, h, Presentation.LAYOUT_SCALE_TO_FIT)
                    )
                )
            )
            .build()
        val latch = CountDownLatch(1)
        var failure: ExportException? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val transformer = Transformer.Builder(context)
                .setVideoMimeType(androidx.media3.common.MimeTypes.VIDEO_H264)
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        latch.countDown()
                    }

                    override fun onError(
                        composition: Composition,
                        exportResult: ExportResult,
                        exportException: ExportException
                    ) {
                        failure = exportException
                        latch.countDown()
                    }
                })
                .build()
            transformer.start(
                Composition.Builder(EditedMediaItemSequence.Builder(item).build()).build(),
                out.absolutePath
            )
        }
        assertTrue("fixture export timed out", latch.await(60, TimeUnit.SECONDS))
        failure?.let { throw it }
        return out
    }

    private fun isRed(p: Int) = Color.red(p) > 150 && Color.green(p) < 90 && Color.blue(p) < 90
    private fun isBlue(p: Int) = Color.blue(p) > 150 && Color.red(p) < 90 && Color.green(p) < 90
    private fun isBlack(p: Int) = Color.red(p) < 40 && Color.green(p) < 40 && Color.blue(p) < 40

    private fun assertRed(p: Int) = assertTrue("expected red, was ${Integer.toHexString(p)}", isRed(p))
    private fun assertBlue(p: Int) = assertTrue("expected blue, was ${Integer.toHexString(p)}", isBlue(p))
    private fun assertBlack(p: Int) = assertTrue("expected black, was ${Integer.toHexString(p)}", isBlack(p))
}
