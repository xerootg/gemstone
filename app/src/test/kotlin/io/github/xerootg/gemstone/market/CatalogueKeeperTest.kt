package io.github.xerootg.gemstone.market

import org.junit.Assert.assertEquals
import org.junit.Test

/** A category page waits for its catalogue while the sources are built, and says it has gone only after. */
class CatalogueKeeperTest {
    @Test
    fun aMissingCatalogueIsAwaitedUntilTheSourcesAreBuilt() {
        assertEquals(Keeper.Awaited, catalogueKeeper(present = false, ready = false))
        assertEquals(Keeper.Gone, catalogueKeeper(present = false, ready = true))
        assertEquals(Keeper.Here, catalogueKeeper(present = true, ready = false))
        assertEquals(Keeper.Here, catalogueKeeper(present = true, ready = true))
    }
}
