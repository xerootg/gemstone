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
}
