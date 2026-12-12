package io.github.xerootg.gemstone.home

import io.github.xerootg.gemstone.ui.GemType
import io.github.xerootg.gemstone.ui.IdentityPicture
import io.github.xerootg.gemstone.ui.RowPicture
import io.github.xerootg.gemstone.ui.RowPictureLarge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InitialTypeTest {
    @Test
    fun theInitialGrowsWithItsTile() {
        assertEquals(GemType.Item, initialType(RowPicture))
        assertEquals(GemType.Pivot, initialType(IdentityPicture))
        assertEquals(GemType.Menu, initialType(RowPictureLarge))
        // Never smaller on a larger tile.
        val sizes = listOf(RowPicture, IdentityPicture, RowPictureLarge).map { initialType(it).fontSize.value }
        assertTrue(sizes.zipWithNext().all { (a, b) -> a <= b })
    }
}
