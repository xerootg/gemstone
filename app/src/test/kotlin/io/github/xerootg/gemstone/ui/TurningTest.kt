package io.github.xerootg.gemstone.ui

import android.view.Surface
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** How a full-screen page turns with the phone, and that every full-screen page turns that way. */
class TurningTest {
    @Test
    fun eachTurnIsPutRightTheShortWayRound() {
        // A display turning clockwise draws everything a quarter clockwise, so the page starts a
        // quarter back the other way.
        assertEquals(-90f, turnBack(Surface.ROTATION_0, Surface.ROTATION_90))
        assertEquals(90f, turnBack(Surface.ROTATION_0, Surface.ROTATION_270))
        assertEquals(90f, turnBack(Surface.ROTATION_90, Surface.ROTATION_0))
        assertEquals(-90f, turnBack(Surface.ROTATION_270, Surface.ROTATION_0))
        assertEquals(-90f, turnBack(Surface.ROTATION_270, Surface.ROTATION_0 + 4))
        // Straight from one side to the other, and upside down, are half turns.
        assertEquals(180f, turnBack(Surface.ROTATION_90, Surface.ROTATION_270))
        assertEquals(180f, turnBack(Surface.ROTATION_0, Surface.ROTATION_180))
        assertEquals(0f, turnBack(Surface.ROTATION_90, Surface.ROTATION_90))
    }

    @Test
    fun aQuarterTurnTakesNineFramesAndAHalfTurnTen() {
        assertEquals(9, turnFrames(90f))
        assertEquals(9, turnFrames(-90f))
        assertEquals(10, turnFrames(180f))
        assertEquals(9, UprightHoldFrames)
    }

    @Test
    fun aQuarterTurnStartsInTheOldShapeAndGrowsIntoTheRoom() {
        // A turned phone's room, 480 by 272: the page starts as the upright 272 by 480 it was.
        assertEquals(IntSize(272, 480), turnedSize(480, 272, -90f, left = 1f))
        assertEquals(IntSize(480, 272), turnedSize(480, 272, -90f, left = 0f))
        // Halfway it is square, its sides moving together at an even pace.
        assertEquals(IntSize(376, 376), turnedSize(480, 272, 90f, left = 0.5f))
    }

    @Test
    fun aHalfTurnKeepsTheRoomsShape() {
        assertEquals(IntSize(272, 480), turnedSize(272, 480, 180f, left = 1f))
        assertEquals(IntSize(272, 480), turnedSize(272, 480, 180f, left = 0.4f))
    }

    @Test
    fun aQuarterTurnIsToldOnceWhicheverOfTheDisplayAndTheConfigurationComesFirst() {
        // The display's notice first: nothing yet, then the turn with the new configuration.
        val early = TurnMemory(Surface.ROTATION_0, upright = true)
        val before = early.turn
        assertSame(before, early.next(Surface.ROTATION_90, upright = true, still = false))
        val turned = early.next(Surface.ROTATION_90, upright = false, still = false)
        assertEquals(-90f, turned.degrees)
        // The configuration first, read with the display's rotation: the turn at once, and the
        // notice after it changes nothing.
        val late = TurnMemory(Surface.ROTATION_0, upright = true)
        val first = late.next(Surface.ROTATION_90, upright = false, still = false)
        assertEquals(-90f, first.degrees)
        assertSame(first, late.next(Surface.ROTATION_90, upright = false, still = false))
        // The configuration first, but read while the display still gives its old rotation:
        // nothing yet, and the turn when the display's notice comes.
        val stale = TurnMemory(Surface.ROTATION_0, upright = true)
        val waiting = stale.turn
        assertSame(waiting, stale.next(Surface.ROTATION_0, upright = false, still = false))
        val told = stale.next(Surface.ROTATION_90, upright = false, still = false)
        assertEquals(-90f, told.degrees)
        assertSame(told, stale.next(Surface.ROTATION_90, upright = false, still = false))
        // Back upright, the controls hold; a half turn needs no new configuration.
        assertTrue(late.next(Surface.ROTATION_0, upright = true, still = false).holding)
        assertEquals(180f, late.next(Surface.ROTATION_180, upright = true, still = false).degrees)
    }

    @Test
    fun theControlsHoldTheirTurnedPlacesOnlyWhileHeld() {
        val held = DisplayTurn(90f, uprightNow = true, holds = true)
        assertFalse(held.upright)
        held.holding = false
        assertTrue(held.upright)
        // Turning away from upright, they jump at once.
        assertFalse(DisplayTurn(-90f, uprightNow = false, holds = false).upright)
        // A turn not yet run starts with all of it to go; no turn has none.
        assertEquals(1f, held.left)
        assertEquals(0f, DisplayTurn(0f, uprightNow = true, holds = false).left)
    }

    /** Every page that takes the whole screen turns its picture and holds its controls the same way. */
    @Test
    fun everyFullScreenPageTurnsItsPicture() {
        val root = File("src/main/kotlin/io/github/xerootg/gemstone")
        val pages = root.walkTopDown().filter { it.isFile && it.extension == "kt" && it.name != "FullScreenWindow.kt" }
            .filter { "FullScreenWindow(" in it.readText() }.toList()
        assertEquals(setOf("PictureViewer.kt", "VideoPlayerScreen.kt"), pages.map { it.name }.toSet())
        for (page in pages) {
            val text = page.readText()
            assertTrue(page.name, "rememberDisplayTurn()" in text)
            assertTrue(page.name, ".turning(turn)" in text)
            assertTrue(page.name, ".heldTurn(turn)" in text)
            assertTrue(page.name, "upright = turn.upright" in text)
        }
    }
}
