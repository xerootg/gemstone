package io.github.xerootg.gemstone.music

import io.github.xerootg.gemstone.ui.ListLead
import org.junit.Assert.assertEquals
import org.junit.Test

class ArtistLayoutTest {
    @Test
    fun theNamesBlockIsFixedForEachLineItTakes() {
        assertEquals(90f, ArtistLayout.nameHeight(1), 0.01f)
        assertEquals(90f + ArtistLayout.NamePitch, ArtistLayout.nameHeight(2), 0.01f)
        // Under the list's gap, the biography's first line box then starts 16 below: 238 from the
        // top of the screen.
        assertEquals(238f, 116f + ListLead + ArtistLayout.nameHeight(1) + 16f, 0.01f)
        // No text still takes the one-line block.
        assertEquals(90f, ArtistLayout.nameHeight(0), 0.01f)
    }

    @Test
    fun linesAreCountedFromTheBaselines() {
        assertEquals(1, ArtistLayout.linesSpanned(100f, 100f, 50f))
        assertEquals(2, ArtistLayout.linesSpanned(100f, 151f, 50.7f))
        assertEquals(3, ArtistLayout.linesSpanned(0f, 99f, 50f))
        assertEquals(1, ArtistLayout.linesSpanned(0f, 10f, 0f))
    }

    @Test
    fun picturesKeepABandNearTheirTop() {
        assertEquals(-0.818f, ArtistLayout.PictureBias, 0.001f)
        assertEquals(-0.692f, ArtistLayout.RelatedBias, 0.001f)
        // The middle when the square sits evenly over the box, and nothing to choose when it fits.
        assertEquals(0f, ArtistLayout.cropBias(140f, 22f, 96f), 0.001f)
        assertEquals(0f, ArtistLayout.cropBias(96f, 0f, 96f), 0f)
        assertEquals(-1f, ArtistLayout.cropBias(140f, -10f, 96f), 0f)
    }

    @Test
    fun picturesAndRelatedArtistsStartOnTheAlbumsLine() {
        // Album rows start 38 below the toolbar, which ends 72 into the section, 56 under the list's gap.
        assertEquals(72f + 38f, ListLead + ArtistLayout.LeadIn, 0f)
        // The catalogue's line stands where a heading's does, 16 below the toolbar.
        assertEquals(72f + 16f, ListLead + ArtistLayout.LeadInLine, 0f)
    }
}
