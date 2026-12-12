package io.github.xerootg.gemstone.pictures

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import io.github.xerootg.gemstone.sources.immich.Picture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewerRulesTest {
    private val screen = Size(1080f, 1920f)

    @Test
    fun aPictureIsFittedWholeIntoTheScreen() {
        assertEquals(Size(1080f, 720f), Zoom.fitted(1.5f, screen))
        assertEquals(Size(960f, 1920f), Zoom.fitted(0.5f, screen))
        assertEquals(screen, Zoom.fitted(0f, screen))
    }

    @Test
    fun zoomStaysBetweenFittedAndTheMostAndCoversTheScreenWhereItOverhangs() {
        val content = Zoom.fitted(1.5f, screen)
        val zoom = Zoom()
        zoom.transform(Offset.Zero, 0.5f, Offset(100f, 100f), content, screen)
        // Never smaller than fitted, and a fitted picture does not move.
        assertEquals(1f, zoom.scale)
        assertEquals(Offset.Zero, zoom.offset)

        zoom.transform(Offset.Zero, 10f, Offset.Zero, content, screen)
        assertEquals(Zoom.MOST, zoom.scale)
        // At 4x the picture is 4320 wide: it may move 1620 either way, but no further. It is
        // 2880 tall on a 1920 screen, so 480 up or down.
        zoom.transform(Offset.Zero, 1f, Offset(5000f, -5000f), content, screen)
        assertEquals(Offset(1620f, -480f), zoom.offset)
    }

    @Test
    fun aDoubleTapZoomsInWhereItLandsAndBackOut() {
        val content = Zoom.fitted(1.5f, screen)
        val zoom = Zoom()
        zoom.toggle(Offset(100f, 50f), content, screen)
        assertEquals(Zoom.DOUBLE_TAP, zoom.scale)
        // The point tapped stays under the finger across; at 2.5x the picture is 1800 tall, still
        // within the screen's height, so it stays centred up and down.
        assertEquals(-150f, zoom.offset.x, 0.01f)
        assertEquals(0f, zoom.offset.y, 0.01f)
        zoom.toggle(Offset(100f, 50f), content, screen)
        assertEquals(1f, zoom.scale)
        assertEquals(Offset.Zero, zoom.offset)
    }

    @Test
    fun theFullSizePictureIsKeptThroughZoomingBackOutUntilThePictureLeavesView() {
        val content = Zoom.fitted(1.5f, screen)
        val zoom = Zoom()
        zoom.transform(Offset.Zero, 1.4f, Offset.Zero, content, screen)
        assertFalse(zoom.deep)
        zoom.transform(Offset.Zero, 1.2f, Offset.Zero, content, screen)
        assertTrue(zoom.deep)
        // Pinching back across the line, or a double tap back to fitted, keeps it.
        zoom.transform(Offset.Zero, 0.5f, Offset.Zero, content, screen)
        assertTrue(zoom.deep)
        zoom.toggle(Offset.Zero, content, screen)
        zoom.toggle(Offset.Zero, content, screen)
        assertEquals(1f, zoom.scale)
        assertTrue(zoom.deep)
        zoom.reset()
        assertFalse(zoom.deep)
    }

    @Test
    fun theSlideshowPassesOverVideosAndGoesRoundOnlyOnceTheListIsWhole() {
        fun p(video: Boolean) = Picture("id", video, 1f, 0, "art")
        val items = listOf(p(false), p(true), p(false), p(true))
        assertEquals(2, nextStill(items, 0, wrap = false))
        // Past the last picture read so far, the rest must be read first.
        assertNull(nextStill(items, 2, wrap = false))
        assertEquals(0, nextStill(items, 2, wrap = true))
        assertNull(nextStill(listOf(p(false)), 0, wrap = true))
    }

    @Test
    fun aFullSizePictureIsReducedToFitTheLimits() {
        assertEquals(1, FullPictures.reduction(4000, 3000))
        // 24 megapixels is halved, and so is anything longer than the longest side.
        assertEquals(2, FullPictures.reduction(6000, 4000))
        assertEquals(2, FullPictures.reduction(8000, 1000))
        assertEquals(4, FullPictures.reduction(12000, 9000))
    }

    @Test
    fun aVideosOwnPlayButtonIsGoneWhileTheControlsAreFullyUp() {
        assertTrue(posterPlayShows(0f))
        assertTrue("fading out as they come in", posterPlayShows(0.5f))
        assertFalse("one round button in the middle at a time", posterPlayShows(1f))
    }
}
