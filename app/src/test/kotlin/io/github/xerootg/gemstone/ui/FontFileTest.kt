package io.github.xerootg.gemstone.ui

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class FontFileTest {
    @Test
    fun readsTheNamesAndAscentAFileGivesItself() {
        val info = FontFile.read(TestFonts.font("Plain Sans", "Light", unitsPerEm = 2000, lineAscent = 1800, windowsAscent = 2100))!!
        assertEquals("Plain Sans", info.family)
        assertEquals("Light", info.style)
        assertEquals("Plain Sans Light", info.label)
        assertEquals(1.05f, info.ascent, 1e-6f)
    }

    @Test
    fun aFaceWithNoWindowsAscentHangsByItsLineAscent() {
        assertEquals(0.8f, FontFile.read(TestFonts.font("Plain Sans", "Regular", windowsAscent = 0))!!.ascent, 1e-6f)
    }

    @Test
    fun aShortOs2TableIsNotReadPastItsEnd() {
        // The bytes after a 68-byte table are the next table's, never an ascent.
        assertEquals(0.8f, FontFile.read(TestFonts.font("Plain Sans", "Regular", os2Length = 68))!!.ascent, 1e-6f)
    }

    @Test
    fun aFaceWithAnAscentNoRealFaceHasIsRefused() {
        assertNull(FontFile.read(TestFonts.font("Plain Sans", "Regular", windowsAscent = 60000)))
        assertNull(FontFile.read(TestFonts.font("Plain Sans", "Regular", lineAscent = 0, windowsAscent = 0)))
        assertNull(FontFile.read(TestFonts.font("Plain Sans", "Regular", lineAscent = -200, windowsAscent = 0)))
    }

    @Test
    fun aFileIsReadAsItsBytesAre() {
        val file = File.createTempFile("face", ".font").apply { deleteOnExit() }
        file.writeBytes(TestFonts.font("Plain Sans", "Bold"))
        assertEquals("Plain Sans Bold", FontFile.read(file)!!.label)
        file.writeBytes("not a font".toByteArray())
        assertNull(FontFile.read(file))
        assertNull(FontFile.read(File(file.parentFile, "missing-${file.name}")))
    }

    @Test
    fun theBuiltInAscentIsTheBundledFacesOwn() {
        for (name in listOf("light", "semilight", "regular", "semibold", "bold")) {
            val info = FontFile.read(File("src/main/res/font/selawik_$name.ttf").readBytes())!!
            assertEquals("Selawik", info.family)
            assertEquals(GemFace.BuiltInAscent, info.ascent, 1e-6f)
        }
    }

    @Test
    fun anythingButASingleWholeFontIsRefused() {
        val font = TestFonts.font("Plain Sans", "Regular")
        assertNull(FontFile.read(ByteArray(0)))
        assertNull(FontFile.read("this is a text file, not a font".toByteArray()))
        // A collection of fonts.
        assertNull(FontFile.read(byteArrayOf(0x74, 0x74, 0x63, 0x66) + font.copyOfRange(4, font.size)))
        // Cut short, so its tables point past its end.
        assertNull(FontFile.read(font.copyOf(font.size - 20)))
    }

    @Test
    fun anEmptyWeightIsDrawnFromTheNearestSuppliedTheLighterOnATie() {
        val supplied = setOf(FaceSlot.Light, FaceSlot.Bold)
        assertEquals(FaceSlot.Light, FaceSlot.nearest(FaceSlot.Light, supplied))
        assertEquals(FaceSlot.Light, FaceSlot.nearest(FaceSlot.SemiLight, supplied))
        assertEquals(FaceSlot.Light, FaceSlot.nearest(FaceSlot.Regular, supplied))
        assertEquals(FaceSlot.Bold, FaceSlot.nearest(FaceSlot.SemiBold, supplied))
        assertEquals(FaceSlot.SemiBold, FaceSlot.nearest(FaceSlot.Light, setOf(FaceSlot.SemiBold)))
        assertNull(FaceSlot.nearest(FaceSlot.Regular, emptySet()))
    }

    @Test
    fun theRampsFamilyIsDrawnByTheFacesInUse() {
        val own = GemFace(FontFamily.Serif, FaceSlot.entries.associateWith { 1f })
        assertEquals(FontFamily.Serif, GemType.Item.inFace(own).fontFamily)
        assertEquals(Selawik, GemType.Item.inFace(GemFace.BuiltIn).fontFamily)
        // A style that names another family keeps it.
        assertEquals(FontFamily.Monospace, GemType.Item.copy(fontFamily = FontFamily.Monospace).inFace(own).fontFamily)
    }

    @Test
    fun theBlackWeightHasItsOwnSlotAndFallsBackToBoldWhenMissing() {
        assertEquals(FaceSlot.Black, FaceSlot.of(FontWeight.Black))
        assertEquals(FaceSlot.Bold, FaceSlot.nearest(FaceSlot.Black, setOf(FaceSlot.Light, FaceSlot.Bold)))
        assertEquals(FaceSlot.Black, FaceSlot.nearest(FaceSlot.Black, setOf(FaceSlot.Bold, FaceSlot.Black)))
        assertEquals(FaceSlot.Regular, FaceSlot.of(FontWeight.Medium))
    }
}
