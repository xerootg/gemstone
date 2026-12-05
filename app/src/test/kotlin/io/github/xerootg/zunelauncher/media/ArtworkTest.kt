package io.github.xerootg.zunelauncher.media

import org.junit.Assert.assertEquals
import org.junit.Test

class ArtworkTest {
    @Test
    fun decodeSizesComeInSteps() {
        assertEquals(64, Artwork.step(1))
        assertEquals(64, Artwork.step(64))
        assertEquals(128, Artwork.step(65))
        assertEquals(512, Artwork.step(400))
        assertEquals(1024, Artwork.step(5000))
    }

    @Test
    fun sampleSizeKeepsTheShortSideBigEnough() {
        assertEquals(1, Artwork.sampleSize(500, 500, 400))
        assertEquals(2, Artwork.sampleSize(1000, 1200, 400))
        assertEquals(4, Artwork.sampleSize(1600, 1600, 400))
        assertEquals(1, Artwork.sampleSize(100, 100, 400))
    }

    @Test
    fun videoFramesComeOutWithTheShortSideAtTheWantedSize() {
        // 1920 x 1080 fitted into a 455 square comes out 455 x 256: short side 256.
        assertEquals(455, Artwork.frameBox(1920, 1080, 256))
        // Turned the other way it is the same box.
        assertEquals(455, Artwork.frameBox(1080, 1920, 256))
        // A small video is not enlarged.
        assertEquals(320, Artwork.frameBox(320, 240, 256))
        assertEquals(0, Artwork.frameBox(0, 0, 256))
    }
}
