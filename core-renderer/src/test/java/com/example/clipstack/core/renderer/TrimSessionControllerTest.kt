package com.example.clipstack.core.renderer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrimSessionControllerTest {

    private val controller = TrimSessionController()

    @Test
    fun `enter trim mode seeds draft from committed values`() {
        controller.setCommittedFractions(0.2f, 0.8f)

        controller.enterTrimMode()

        val snapshot = controller.snapshot()
        assertTrue(snapshot.isInTrimMode)
        assertEquals(0.2f, snapshot.draftStartFrac)
        assertEquals(0.8f, snapshot.draftEndFrac)
        assertEquals(TrimHandle.START, snapshot.activeHandle)
    }

    @Test
    fun `update draft keeps active handle and active window`() {
        controller.enterTrimMode()

        controller.updateDraft(start = 0.15f, end = 0.65f, anchorToStart = false)

        val snapshot = controller.snapshot()
        val activeWindow = controller.activeWindow(durationMs = 10_000L)
        assertEquals(0.15f, snapshot.draftStartFrac)
        assertEquals(0.65f, snapshot.draftEndFrac)
        assertEquals(TrimHandle.END, snapshot.activeHandle)
        assertEquals(1_500L, activeWindow.startMs)
        assertEquals(6_500L, activeWindow.endMs)
    }

    @Test
    fun `apply draft commits values and exits trim mode`() {
        controller.setCommittedFractions(0.1f, 0.9f)
        controller.enterTrimMode()
        controller.updateDraft(start = 0.25f, end = 0.75f, anchorToStart = true)

        controller.applyDraft()

        val snapshot = controller.snapshot()
        val committedWindow = controller.committedWindow(durationMs = 20_000L)
        assertFalse(snapshot.isInTrimMode)
        assertNull(snapshot.activeHandle)
        assertEquals(0.25f, snapshot.committedStartFrac)
        assertEquals(0.75f, snapshot.committedEndFrac)
        assertEquals(5_000L, committedWindow.startMs)
        assertEquals(15_000L, committedWindow.endMs)
    }

    @Test
    fun `cancel draft restores committed values`() {
        controller.setCommittedFractions(0.3f, 0.7f)
        controller.enterTrimMode()
        controller.updateDraft(start = 0.4f, end = 0.6f, anchorToStart = true)

        controller.cancelDraft()

        val snapshot = controller.snapshot()
        assertFalse(snapshot.isInTrimMode)
        assertEquals(0.3f, snapshot.draftStartFrac)
        assertEquals(0.7f, snapshot.draftEndFrac)
        assertEquals(0.3f, snapshot.committedStartFrac)
        assertEquals(0.7f, snapshot.committedEndFrac)
    }
}
