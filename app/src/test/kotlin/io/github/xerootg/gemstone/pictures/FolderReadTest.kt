package io.github.xerootg.gemstone.pictures

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** A section shows only folders read from the source it is using now. */
class FolderReadTest {
    private class Source

    @Test
    fun foldersFromTheSourceInUseShow() {
        val source = Source()
        assertEquals("folders", readFrom(source to "folders", source))
    }

    @Test
    fun foldersOutliveNoSourceOrAnotherSource() {
        val first = Source()
        // The source went: what it read is not shown, so the section waits again.
        assertNull(readFrom(first to "folders", null))
        // A new source came: the old one's folders are not shown against it.
        assertNull(readFrom(first to "folders", Source()))
        assertNull(readFrom<Source, String>(null, first))
    }
}
