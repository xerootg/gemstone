package io.github.xerootg.zunelauncher.pictures

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SharedFilesTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun aPictureKeepsItsOwnNameMadeSafe() {
        assertEquals("IMG_1234.HEIC", SharedFiles.safeName("IMG_1234.HEIC", "image/heic"))
        assertEquals("beach_day_.jpg", SharedFiles.safeName("beach day!.jpg", "image/jpeg"))
        // Only the last part of a path, and never a hidden file or a way out of the folder.
        assertEquals("passwd", SharedFiles.safeName("../../etc/passwd", null))
        assertEquals("evil.png", SharedFiles.safeName("..\\evil.png", "image/png"))
        assertEquals("profile", SharedFiles.safeName(".profile", null))
        // No name at all, or none left once made safe, still gives one, with the type's extension.
        assertEquals("picture.jpg", SharedFiles.safeName("", "image/jpeg"))
        assertEquals("picture.png", SharedFiles.safeName("...", "image/png"))
        assertEquals("scan.webp", SharedFiles.safeName("scan", "image/webp"))
        // A copy in another type takes that type's extension in place of the original's, dots in its name or not.
        assertEquals("trip.2025.jpg", SharedFiles.safeName("trip.2025.NEF", "image/jpeg", retyped = true))
        assertEquals("DSC_1.webp", SharedFiles.safeName("DSC_1.dng", "image/webp", retyped = true))
        // A very long name is cut, keeping its extension.
        val long = SharedFiles.safeName("a".repeat(300) + ".jpeg", "image/jpeg")
        assertTrue(long.length <= 96)
        assertTrue(long.endsWith(".jpeg"))
    }

    @Test
    fun eachPictureHasAFolderOfItsOwnNamedByItsId() {
        val files = SharedFiles(temp.root)
        val file = files.fileFor("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa", "IMG_1.JPG", "image/jpeg")
        assertEquals("IMG_1.JPG", file.name)
        assertEquals("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa", file.parentFile!!.name)
        assertEquals(temp.root, file.parentFile!!.parentFile)
        assertEquals("_.._x", SharedFiles.folderName("/../x"))
    }

    @Test
    fun oldSharesGoAfterADayAndOnlyTheNewestFewStay() {
        var now = 10 * SharedFiles.KEEP_MS
        val files = SharedFiles(temp.root) { now }
        fun shared(name: String, age: Long) = temp.newFolder(name).also {
            it.resolve("p.jpg").writeText("x")
            it.setLastModified(now - age)
        }
        val fresh = shared("fresh", 60_000)
        val stale = shared("stale", SharedFiles.KEEP_MS + 1)
        files.cleanUp()
        assertTrue(fresh.exists())
        assertFalse(stale.exists())

        // More than the most kept: the oldest go, however young.
        val many = (0 until SharedFiles.KEEP_COUNT + 3).map { shared("n$it", 1000L * (it + 2)) }
        files.cleanUp()
        val left = temp.root.listFiles()!!.map { it.name }.toSet()
        assertEquals(SharedFiles.KEEP_COUNT, left.size)
        assertFalse(many.last().exists())
        assertTrue(many.first().exists())

        // The one just made always stays, even past the rule.
        now += 2 * SharedFiles.KEEP_MS
        val keep = files.fileFor("n0", "p.jpg", null)
        files.cleanUp(keep)
        assertEquals(listOf("n0"), temp.root.listFiles()!!.map { it.name })
    }
}
