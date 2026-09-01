package com.example.clipstack.core.export

import com.example.clipstack.domain.Subtitle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Subtitle timings are absolute positions in the source video, while clipping
 * re-bases the export's composition timeline to zero. Without the shift every
 * caption lands late by exactly the trim offset.
 */
class SubtitleTrimShiftTest {

    private fun subtitle(start: Long, end: Long) = Subtitle(
        id = "s",
        text = "hello",
        startTimeMs = start,
        endTimeMs = end
    )

    private val untrimmedEnd = Long.MAX_VALUE

    @Test
    fun `shifts a subtitle back by the trim offset`() {
        val shifted = shiftSubtitleIntoTrim(subtitle(12_000, 14_000), trimStartMs = 10_000, trimEndMs = 30_000)

        assertEquals(2_000L, shifted!!.startTimeMs)
        assertEquals(4_000L, shifted.endTimeMs)
    }

    @Test
    fun `drops subtitles that end before the trim starts`() {
        assertNull(shiftSubtitleIntoTrim(subtitle(1_000, 5_000), trimStartMs = 10_000, trimEndMs = 30_000))
    }

    @Test
    fun `drops subtitles that start after the trim ends`() {
        assertNull(shiftSubtitleIntoTrim(subtitle(31_000, 35_000), trimStartMs = 10_000, trimEndMs = 30_000))
    }

    @Test
    fun `clamps a subtitle straddling the trim start to zero`() {
        val shifted = shiftSubtitleIntoTrim(subtitle(8_000, 12_000), trimStartMs = 10_000, trimEndMs = 30_000)

        assertEquals("must not go negative", 0L, shifted!!.startTimeMs)
        assertEquals(2_000L, shifted.endTimeMs)
    }

    @Test
    fun `clamps a subtitle straddling the trim end`() {
        val shifted = shiftSubtitleIntoTrim(subtitle(28_000, 40_000), trimStartMs = 10_000, trimEndMs = 30_000)

        assertEquals(18_000L, shifted!!.startTimeMs)
        assertEquals("must not outlast the export", 20_000L, shifted.endTimeMs)
    }

    @Test
    fun `is a no-op when nothing is trimmed`() {
        val original = subtitle(3_000, 6_000)

        val shifted = shiftSubtitleIntoTrim(original, trimStartMs = 0, trimEndMs = untrimmedEnd)

        assertEquals(original, shifted)
    }

    @Test
    fun `preserves an open-ended subtitle`() {
        val shifted = shiftSubtitleIntoTrim(subtitle(0, Long.MAX_VALUE), trimStartMs = 10_000, trimEndMs = 30_000)

        assertEquals(0L, shifted!!.startTimeMs)
        assertEquals(Long.MAX_VALUE, shifted.endTimeMs)
    }

    @Test
    fun `keeps styling untouched`() {
        val original = subtitle(12_000, 14_000).copy(fontSize = 72f, positionY = 0.25f)

        val shifted = shiftSubtitleIntoTrim(original, trimStartMs = 10_000, trimEndMs = 30_000)!!

        assertEquals(72f, shifted.fontSize, 0f)
        assertEquals(0.25f, shifted.positionY, 0f)
        assertEquals(original.text, shifted.text)
    }
}
