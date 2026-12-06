package io.github.xerootg.zunelauncher.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeLayersTest {
    private val near = 0.5f

    // A screen 611 units tall, as a tall phone is on the 272-unit canvas.
    private val height = 611f

    @Test
    fun theMenuAtTheBackStartsItsWordsBesideTheQuickList() {
        // A word's box starts 60 units into the menu layer.
        val wordLeft = HomeLayers.menuShift(1f) + HomeLayers.menuScale(1f) * 60f
        assertEquals(211f, wordLeft, near)
        assertEquals(0f, HomeLayers.menuShift(0f), 0f)
        assertEquals(1f, HomeLayers.menuScale(0f), 0f)
    }

    @Test
    fun theQuickListsContentFitsTheStripAtTheBack() {
        // Content runs from a row's 8-unit inset to 164 units past it.
        val scale = HomeLayers.quickScale(0f)
        val left = HomeLayers.quickLeft(0f) + scale * 8f
        val right = HomeLayers.quickLeft(0f) + scale * (8f + 164f)
        assertEquals(7f, left, near)
        assertEquals(53f, right, near)
        assertTrue("clear of the menu word at 60", right < 60f)
    }

    @Test
    fun theQuickListInFrontStopsShortOfTheMenusWords() {
        val scale = HomeLayers.quickScale(1f)
        val left = HomeLayers.quickLeft(1f) + scale * 8f
        val right = HomeLayers.quickLeft(1f) + scale * (8f + 164f)
        assertEquals(36f, left, near)
        assertEquals(191f, right, 1f)
        assertTrue("a gutter before the menu at the back", right < 211f - 15f)
        // Its text stays left of the 30 percent that goes back to the menu.
        assertTrue(right <= 272f * 0.7f)
    }

    @Test
    fun theQuickListAlwaysReachesTheFootOfTheScreen() {
        for (step in 0..10) {
            val r = step / 10f
            val bottom = HomeLayers.quickTop(r, height) + HomeLayers.quickHeight(r, height) * HomeLayers.quickScale(r)
            assertEquals("at $r", height, bottom, 0.01f)
        }
        assertEquals(0.28f * height, HomeLayers.quickTop(0f, height), 0.01f)
        assertEquals(0f, HomeLayers.quickTop(1f, height), 0f)
    }

    @Test
    fun theFirstEntryStartsPastMostOfTheFadeAtTheBackAndNearTheTopInFront() {
        val back = HomeLayers.quickContentTop(0f, front = 34f) * HomeLayers.quickScale(0f)
        assertEquals(HomeLayers.BackContentTop, back, 0.01f)
        assertTrue(back < HomeLayers.FadeUnits)
        assertEquals(34f, HomeLayers.quickContentTop(1f, front = 34f), 0f)
    }

    @Test
    fun theQuickListsLayerCoversItsRowsAndStaysANarrowStripAtTheBack() {
        for (step in 0..10) {
            val r = step / 10f
            val rows = HomeLayers.quickLeft(r) + HomeLayers.QuickWidth * HomeLayers.quickScale(r)
            assertTrue("at $r", HomeLayers.quickRight(r) > rows)
            assertTrue("at $r", HomeLayers.quickRight(r) <= 272f)
        }
        // At the back the layer is about a quarter of the screen's width, clear of the menu's words.
        assertTrue(HomeLayers.quickRight(0f) < 64f)
    }

    @Test
    fun theQuickListsLayerIsNarrowedOnlyBehindAndNeverPastTheScreen() {
        val screen = 1080
        for (step in 0..9) {
            val r = step / 10f
            val width = HomeLayers.layerWidth(r, screen)
            // Wide enough for the list's rows where they are drawn, and narrower than the screen.
            val rows = (HomeLayers.quickLeft(r) + HomeLayers.QuickWidth * HomeLayers.quickScale(r)) * screen / 272f
            assertTrue("at $r", width > rows)
            assertTrue("at $r", width < screen)
        }
        assertEquals(screen, HomeLayers.layerWidth(1f, screen))
    }
}
