package io.github.xerootg.gemstone.data

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Typeface
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import io.github.xerootg.gemstone.ui.FaceSlot
import io.github.xerootg.gemstone.ui.TestFonts
import io.github.xerootg.gemstone.ui.GemFace
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

// Under Robolectric, for the typefaces the faces are made of.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class OwnFontsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val dir get() = File(folder.root, "fonts")

    // The test fonts are not ones Android could draw with, so loading is decided here.
    private fun fonts(load: (File) -> Typeface? = { Typeface.DEFAULT }) = OwnFonts(dir, load)

    /** The fonts as the launcher finds them when it starts. */
    private suspend fun started(load: (File) -> Typeface? = { Typeface.DEFAULT }) = fonts(load).also { it.load() }

    private suspend fun OwnFonts.add(slot: FaceSlot, bytes: ByteArray) = add(slot) { bytes.inputStream() }

    @Test
    fun aKeptFontIsCopiedAndNamedByWhatItSays() = runTest {
        val fonts = fonts()
        assertEquals(OwnFonts.Added.Kept, fonts.add(FaceSlot.Light, TestFonts.font("Plain Sans", "Light")))
        assertEquals("Plain Sans Light", fonts.stored.getValue(FaceSlot.Light).info!!.label)
        assertEquals(1, dir.listFiles()!!.size)
        // Nothing is read until asked for, then it is as it was left.
        val later = fonts()
        assertFalse(later.ready)
        assertTrue(later.stored.isEmpty())
        later.load()
        assertEquals("Plain Sans Light", later.stored.getValue(FaceSlot.Light).info!!.label)
    }

    @Test
    fun aFileThatIsNotAFontIsRefusedAndNothingChanges() = runTest {
        val fonts = fonts()
        fonts.add(FaceSlot.Light, TestFonts.font("Plain Sans", "Light"))
        val before = fonts.stored
        val face = fonts.face
        assertEquals(OwnFonts.Added.NotAFont, fonts.add(FaceSlot.Light, "not a font".toByteArray()))
        assertEquals(OwnFonts.Added.NotAFont, fonts.add(FaceSlot.Bold, "not a font".toByteArray()))
        assertEquals(before, fonts.stored)
        assertSame(face, fonts.face)
        assertEquals(1, dir.listFiles()!!.size)
    }

    @Test
    fun aFileThatCannotBeReadIsRefusedAndNothingChanges() = runTest {
        val fonts = fonts()
        assertEquals(OwnFonts.Added.Unreadable, fonts.add(FaceSlot.Light) { null })
        assertEquals(OwnFonts.Added.Unreadable, fonts.add(FaceSlot.Light) { throw SecurityException("gone") })
        assertTrue(fonts.stored.isEmpty())
        assertTrue(dir.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun aFontAndroidCannotLoadIsRefusedAndNotKept() = runTest {
        val fonts = fonts(load = { null })
        assertEquals(OwnFonts.Added.NotAFont, fonts.add(FaceSlot.Light, TestFonts.font("Plain Sans", "Light")))
        assertTrue(fonts.stored.isEmpty())
        assertTrue(dir.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun emptyWeightsAreDrawnFromTheNearestSuppliedFace() = runTest {
        val fonts = fonts()
        fonts.add(FaceSlot.Light, TestFonts.font("Plain Sans", "Light", windowsAscent = 900))
        fonts.add(FaceSlot.Bold, TestFonts.font("Plain Sans", "Bold", windowsAscent = 950))
        val face = fonts.faceFor(chosen = true)
        assertEquals(0.9f, face.ascent(FontWeight.Normal), 1e-6f)
        assertEquals(0.9f, face.ascent(FontWeight.Medium), 1e-6f)
        assertEquals(0.95f, face.ascent(FontWeight.SemiBold), 1e-6f)
        assertEquals(0.95f, face.ascent(FontWeight.Black), 1e-6f)
        assertFalse(face.hasBlack)
    }

    @Test
    fun supplyingABlackFaceUsesItDirectlyWithoutFallback() = runTest {
        val fonts = fonts()
        fonts.add(FaceSlot.Light, TestFonts.font("Plain Sans", "Light", windowsAscent = 900))
        fonts.add(FaceSlot.Bold, TestFonts.font("Plain Sans", "Bold", windowsAscent = 950))
        fonts.add(FaceSlot.Black, TestFonts.font("Plain Sans", "Black", windowsAscent = 1050))
        val face = fonts.faceFor(chosen = true)
        assertTrue(face.hasBlack)
        assertEquals(0.95f, face.ascent(FontWeight.Bold), 1e-6f)
        assertEquals(1.05f, face.ascent(FontWeight.Black), 1e-6f)
    }

    @Test
    fun replaceAllReplacesEverySlotAtomicallyAndRemovesOldFiles() = runTest {
        val fonts = fonts()
        fonts.add(FaceSlot.Light, TestFonts.font("Old Sans", "Light"))
        val batch = mapOf(
            FaceSlot.Light to TestFonts.font("New Sans", "Light"),
            FaceSlot.SemiLight to TestFonts.font("New Sans", "SemiLight"),
            FaceSlot.Regular to TestFonts.font("New Sans", "Regular"),
            FaceSlot.SemiBold to TestFonts.font("New Sans", "SemiBold"),
            FaceSlot.Bold to TestFonts.font("New Sans", "Bold"),
            FaceSlot.Black to TestFonts.font("New Sans", "Black", windowsAscent = 1100),
        )
        assertEquals(OwnFonts.Added.Kept, fonts.replaceAll(batch))
        assertEquals(6, fonts.stored.size)
        assertEquals(6, dir.listFiles()!!.size)
        assertEquals("New Sans Black", fonts.stored.getValue(FaceSlot.Black).info!!.label)
        val face = fonts.faceFor(chosen = true)
        assertTrue(face.hasBlack)
        assertEquals(1.1f, face.ascent(FontWeight.Black), 1e-6f)
    }

    @Test
    fun replaceAllLeavesExistingFontsUnchangedIfAnyEntryIsInvalid() = runTest {
        val fonts = fonts()
        fonts.add(FaceSlot.Light, TestFonts.font("Old Sans", "Light"))
        val before = fonts.stored
        val faceBefore = fonts.face
        val brokenBatch = mapOf(
            FaceSlot.Light to TestFonts.font("New Sans", "Light"),
            FaceSlot.Bold to "not a font".toByteArray(),
        )
        assertEquals(OwnFonts.Added.NotAFont, fonts.replaceAll(brokenBatch))
        assertEquals(before, fonts.stored)
        assertSame(faceBefore, fonts.face)
        assertEquals(1, dir.listFiles()!!.size)
    }

    @Test
    fun importZuneFirmwareReportsFailureWithoutChangingStoredFonts() = runTest {
        val fonts = fonts()
        fonts.add(FaceSlot.Light, TestFonts.font("Old Sans", "Light"))
        val before = fonts.stored
        var importedCalled = false
        fonts.importZuneFirmware(folder.newFolder("fw-bad"), { "not firmware".toByteArray().inputStream() }) {
            importedCalled = true
        }
        assertFalse(fonts.importing)
        assertFalse(importedCalled)
        assertEquals(before, fonts.stored)
        assertTrue(fonts.firmwareStatus!!.contains("not a valid zune hd firmware"))
        fonts.clearFirmwareStatus()
        assertNull(fonts.firmwareStatus)
    }

    @Test
    fun chromeIsHiddenWhenBundledFaceIsChosenAndClearedOnRemoveAll() = runTest {
        val fakeBitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888).asImageBitmap()
        val seenFallbacks = mutableListOf<Int>()
        val own = OwnFonts(
            dir = dir,
            loadWithFallbacks = { _, fb -> seenFallbacks += fb.size; Typeface.DEFAULT },
            decodeImage = { fakeBitmap },
        )
        // Seed stored slot, fallback and chrome files directly as importZuneFirmware writes them.
        dir.mkdirs()
        File(dir, "Light-100.font").writeBytes(TestFonts.font("Plain Sans", "Light"))
        File(dir, "fallback-ja-101.font").writeBytes(TestFonts.font("Meiryo", "Regular"))
        File(dir, "chrome-StarHalo-102.png").writeBytes(byteArrayOf(1, 2, 3, 4))

        own.load()
        assertEquals(1, own.fallbackCount)
        assertEquals(listOf(1), seenFallbacks)
        assertEquals(1, own.chrome.count)
        assertSame(fakeBitmap, own.chromeFor(chosen = true).starHalo)
        assertNull(own.chromeFor(chosen = false).starHalo)

        own.removeAll()
        assertEquals(0, own.fallbackCount)
        assertEquals(0, own.chrome.count)
        assertTrue(dir.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun replaceAllDeletesCorruptFallbackAndStaleChromeFiles() = runTest {
        dir.mkdirs()
        File(dir, "Light-100.font").writeBytes(TestFonts.font("Old Sans", "Light"))
        File(dir, "fallback-ja-101.font").writeBytes("corrupt".toByteArray())
        File(dir, "chrome-StarHalo-102.png").writeBytes(byteArrayOf(1, 2, 3, 4))

        val own = fonts()
        own.load()
        assertEquals(0, own.fallbackCount)
        assertEquals(OwnFonts.Added.Kept, own.replaceAll(mapOf(FaceSlot.Light to TestFonts.font("New Sans", "Light"))))
        assertEquals(1, dir.listFiles()!!.size)
    }

    @Test
    fun withNoneSuppliedOrNotChosenTheBuiltInFaceIsUsed() = runTest {
        val fonts = fonts()
        assertSame(GemFace.BuiltIn, fonts.faceFor(chosen = true))
        fonts.add(FaceSlot.Regular, TestFonts.font("Plain Sans", "Regular"))
        assertSame(GemFace.BuiltIn, fonts.faceFor(chosen = false))
    }

    @Test
    fun chosenWithNoFilesStoredStartsOnTheBuiltInFaceWithNothingBroken() = runTest {
        // As after importing settings with the owner's fonts chosen: the choice came, the files did not.
        val fonts = started()
        assertTrue(fonts.ready)
        assertTrue(fonts.stored.isEmpty())
        assertFalse(fonts.broken)
        assertSame(GemFace.BuiltIn, fonts.faceFor(chosen = true))
    }

    @Test
    fun aStoredFontThatNoLongerLoadsFallsBackToTheBuiltInFace() = runTest {
        fonts().add(FaceSlot.Regular, TestFonts.font("Plain Sans", "Regular"))
        val later = started(load = { null })
        assertTrue(later.broken)
        assertNull(later.stored.getValue(FaceSlot.Regular).info)
        assertSame(GemFace.BuiltIn, later.faceFor(chosen = true))
        // The file stays until the owner removes it.
        assertEquals(1, dir.listFiles()!!.size)
    }

    @Test
    fun aDamagedStoredFileFallsBackToTheBuiltInFace() = runTest {
        fonts().add(FaceSlot.Regular, TestFonts.font("Plain Sans", "Regular"))
        dir.listFiles()!!.single().writeBytes("damaged".toByteArray())
        assertSame(GemFace.BuiltIn, started().faceFor(chosen = true))
    }

    @Test
    fun eachFileIsLoadedOnceHoweverManyWeightsItDraws() = runTest {
        val loads = mutableListOf<File>()
        val fonts = fonts { loads += it; Typeface.DEFAULT }
        fonts.add(FaceSlot.Light, TestFonts.font("Plain Sans", "Light"))
        fonts.add(FaceSlot.Bold, TestFonts.font("Plain Sans", "Bold"))
        assertEquals(2, loads.size)
        loads.clear()
        started { loads += it; Typeface.DEFAULT }.also { assertEquals(2, loads.size) }
    }

    @Test
    fun leftoversOfAnInterruptedCopyOrReplaceAreClearedAway() = runTest {
        fonts().add(FaceSlot.Light, TestFonts.font("Plain Sans", "Light"))
        val kept = dir.listFiles()!!.single()
        File(dir, "Light-1.font").writeBytes(TestFonts.font("Old Sans", "Light"))
        File(dir, "Bold.part").writeBytes(TestFonts.font("Half Sans", "Bold").copyOf(40))
        val fonts = started()
        assertEquals("Plain Sans Light", fonts.stored.getValue(FaceSlot.Light).info!!.label)
        assertEquals(setOf(FaceSlot.Light), fonts.stored.keys)
        assertEquals(listOf(kept), dir.listFiles()!!.toList())
    }

    @Test
    fun replacingAFaceKeepsOneFileAndRemovingDeletesThemAll() = runTest {
        val fonts = fonts()
        fonts.add(FaceSlot.Light, TestFonts.font("Plain Sans", "Light"))
        fonts.add(FaceSlot.Light, TestFonts.font("Other Sans", "Light"))
        fonts.add(FaceSlot.Bold, TestFonts.font("Other Sans", "Bold"))
        assertEquals(2, dir.listFiles()!!.size)
        assertEquals("Other Sans Light", fonts.stored.getValue(FaceSlot.Light).info!!.label)
        fonts.removeAll()
        assertTrue(fonts.stored.isEmpty())
        assertFalse(fonts.broken)
        assertTrue(dir.listFiles().orEmpty().isEmpty())
        assertSame(GemFace.BuiltIn, fonts.faceFor(chosen = true))
    }
}
