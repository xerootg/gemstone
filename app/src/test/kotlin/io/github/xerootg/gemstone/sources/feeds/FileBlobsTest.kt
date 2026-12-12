package io.github.xerootg.gemstone.sources.feeds

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class FileBlobsTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun aFileLeftOnlyAsItsBackupIsListedUnderItsOwnNameAndReadBack() {
        val dir = folder.newFolder("waiting")
        // A write cut short after the old text was set aside and before the new one was in place.
        dir.resolve("ratings-abc.json.bak").writeText("old")
        // A new copy never finished does not count.
        dir.resolve("ratings-def.json.new").writeText("half")
        dir.resolve("places-ghi.json").writeText("kept")
        dir.resolve("places-ghi.json.bak").writeText("older")
        val blobs = FileBlobs(dir)
        assertEquals(setOf("ratings-abc.json", "places-ghi.json"), blobs.names().toSet())
        assertEquals(2, blobs.names().size)
        assertEquals("old", blobs.read("ratings-abc.json"))
    }
}
