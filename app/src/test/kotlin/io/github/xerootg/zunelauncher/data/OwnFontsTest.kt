package io.github.xerootg.zunelauncher.data

import android.app.Application
import androidx.compose.ui.text.font.FontWeight
import io.github.xerootg.zunelauncher.ui.FaceSlot
import io.github.xerootg.zunelauncher.ui.TestFonts
import io.github.xerootg.zunelauncher.ui.ZuneFace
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

// Under Robolectric, as a face made of a file loads it as it is made.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class OwnFontsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val dir get() = File(folder.root, "fonts")

    // The test fonts are not ones Android could draw with, so loading is decided here.
    private fun fonts(canLoad: (File) -> Boolean = { true }) = OwnFonts(dir, canLoad)

    @Test
    fun aKeptFontIsCopiedAndNamedByWhatItSays() = runTest {
        val fonts = fonts()
        assertEquals(OwnFonts.Added.Kept, fonts.add(FaceSlot.Light, TestFonts.font("Plain Sans", "Light")))
        assertEquals("Plain Sans Light", fonts.stored.getValue(FaceSlot.Light).info!!.label)
        assertEquals(1, dir.listFiles()!!.size)
        // Read again as the launcher starts.
        assertEquals("Plain Sans Light", fonts().stored.getValue(FaceSlot.Light).info!!.label)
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
    fun aFontAndroidCannotLoadIsRefusedAndNotKept() = runTest {
        val fonts = fonts(canLoad = { false })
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
    }

    @Test
    fun withNoneSuppliedOrNotChosenTheBuiltInFaceIsUsed() = runTest {
        val fonts = fonts()
        assertSame(ZuneFace.BuiltIn, fonts.faceFor(chosen = true))
        fonts.add(FaceSlot.Regular, TestFonts.font("Plain Sans", "Regular"))
        assertSame(ZuneFace.BuiltIn, fonts.faceFor(chosen = false))
    }

    @Test
    fun aStoredFontThatNoLongerLoadsFallsBackToTheBuiltInFace() = runTest {
        fonts().add(FaceSlot.Regular, TestFonts.font("Plain Sans", "Regular"))
        val later = fonts(canLoad = { false })
        assertTrue(later.broken)
        assertNull(later.stored.getValue(FaceSlot.Regular).info)
        assertSame(ZuneFace.BuiltIn, later.faceFor(chosen = true))
        // The file stays until the owner removes it.
        assertEquals(1, dir.listFiles()!!.size)
    }

    @Test
    fun aDamagedStoredFileFallsBackToTheBuiltInFace() = runTest {
        fonts().add(FaceSlot.Regular, TestFonts.font("Plain Sans", "Regular"))
        dir.listFiles()!!.single().writeBytes("damaged".toByteArray())
        assertSame(ZuneFace.BuiltIn, fonts().faceFor(chosen = true))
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
        assertSame(ZuneFace.BuiltIn, fonts.faceFor(chosen = true))
    }
}
