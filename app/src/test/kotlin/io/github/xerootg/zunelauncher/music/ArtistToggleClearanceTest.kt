package io.github.xerootg.zunelauncher.music

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtistToggleClearanceTest {
    // Noise control's lit halo ends here on now playing: 20 down, half of a 64-unit cell and half
    // of a 65-unit halo below that.
    private val toggleBottom = 20f + (64f + 65f) / 2f

    @Test
    fun aOneLineNameClearsTheControlWithNoSpareHeight() {
        assertFalse(artistMeetsToggle(1, 0f, toggleBottom))
    }

    @Test
    fun aTwoLineNameReachesTheControlWithNoSpareHeight() {
        assertTrue(artistMeetsToggle(2, 0f, toggleBottom))
    }

    @Test
    fun enoughSpareHeightMovesATwoLineNameClear() {
        // Its first baseline is 15.5 into the block and its marks reach 36 above that, so the
        // block must move down 19 to leave the 2-unit gap.
        assertTrue(artistMeetsToggle(2, 18f, toggleBottom))
        assertFalse(artistMeetsToggle(2, 19f, toggleBottom))
        assertFalse(artistMeetsToggle(2, 60f, toggleBottom))
    }
}
