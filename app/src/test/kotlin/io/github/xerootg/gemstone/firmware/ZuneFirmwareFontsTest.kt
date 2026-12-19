package io.github.xerootg.gemstone.firmware

import io.github.xerootg.gemstone.data.formatFirmwareImportSuccess
import io.github.xerootg.gemstone.ui.FaceSlot
import io.github.xerootg.gemstone.ui.FontFile
import io.github.xerootg.gemstone.ui.TestFonts
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.Deflater

class ZuneFirmwareFontsTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun extractsAllSixFontsFromCabWithB000ffExtBin() {
        val fontFiles = syntheticZegoeFonts()
        val extBin = buildB000ff(buildXipRom(fontFiles))
        val cab = buildCab(
            entries = listOf("NK.bin" to "nk-placeholder".toByteArray(), "EXT.bin" to extBin),
            compress = CabCompress.NONE,
        )

        val workDir = folder.newFolder("work")
        val result = ZuneFirmwareFonts.extract(workDir) { cab.inputStream() }
        assertTrue("Expected Ready, got $result", result is ZuneFirmwareFonts.Result.Ready)
        result as ZuneFirmwareFonts.Result.Ready
        assertEquals(ZuneFirmwareFonts.sha256Hex(cab), result.firmwareSha256)
        assertNull(result.matchedVersion)
        assertFalse(result.allFontHashesMatch)
        assertEquals(FaceSlot.entries.toSet(), result.fonts.keys)
        for (expected in ZuneFirmwareFonts.ExpectedFonts) {
            val extracted = result.fonts.getValue(expected.slot)
            assertArrayEquals(fontFiles.getValue(expected.fileName), extracted.bytes)
            assertEquals(ZuneFirmwareFonts.sha256Hex(extracted.bytes), extracted.sha256)
            assertEquals(expected.fileName, extracted.fileName)
            assertTrue(FontFile.read(extracted.bytes) != null)
        }
        assertTrue("Temp files must be removed", workDir.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun extractsAllSixFontsFromMszipCab() {
        val fontFiles = syntheticZegoeFonts()
        val extBin = buildB000ff(buildXipRom(fontFiles))
        val cab = buildCab(
            entries = listOf("NK.bin" to ByteArray(40000) { (it and 0xFF).toByte() }, "EXT.bin" to extBin),
            compress = CabCompress.MSZIP,
        )

        val result = ZuneFirmwareFonts.extract(folder.newFolder("work-mszip")) { cab.inputStream() }
        assertTrue("Expected Ready, got $result", result is ZuneFirmwareFonts.Result.Ready)
        result as ZuneFirmwareFonts.Result.Ready
        assertEquals(6, result.fonts.size)
        for (expected in ZuneFirmwareFonts.ExpectedFonts) {
            assertArrayEquals(fontFiles.getValue(expected.fileName), result.fonts.getValue(expected.slot).bytes)
        }
    }

    @Test
    fun extractsAllSixFontsFromLzxUncompressedBlockCab() {
        val fontFiles = syntheticZegoeFonts()
        val extBin = buildB000ff(buildXipRom(fontFiles))
        val cab = buildCab(
            entries = listOf("EXT.bin" to extBin),
            compress = CabCompress.LZX16_UNCOMPRESSED,
        )

        val result = ZuneFirmwareFonts.extract(folder.newFolder("work-lzx")) { cab.inputStream() }
        assertTrue("Expected Ready, got $result", result is ZuneFirmwareFonts.Result.Ready)
        result as ZuneFirmwareFonts.Result.Ready
        assertEquals(6, result.fonts.size)
        for (expected in ZuneFirmwareFonts.ExpectedFonts) {
            assertArrayEquals(fontFiles.getValue(expected.fileName), result.fonts.getValue(expected.slot).bytes)
        }
    }

    @Test
    fun extractsAllSixFontsDirectlyFromExtBinOrFlatNb0() {
        val fontFiles = syntheticZegoeFonts()
        val nb0 = buildXipRom(fontFiles)
        val extBin = buildB000ff(nb0)

        for (payload in listOf(extBin, nb0)) {
            val result = ZuneFirmwareFonts.extract(folder.newFolder()) { payload.inputStream() }
            assertTrue("Expected Ready, got $result", result is ZuneFirmwareFonts.Result.Ready)
            result as ZuneFirmwareFonts.Result.Ready
            assertEquals(6, result.fonts.size)
            for (expected in ZuneFirmwareFonts.ExpectedFonts) {
                assertArrayEquals(fontFiles.getValue(expected.fileName), result.fonts.getValue(expected.slot).bytes)
            }
        }
    }

    @Test
    fun rejectsCorruptB000ffChecksumAndCorruptCabChecksum() {
        val fontFiles = syntheticZegoeFonts()
        val extBin = buildB000ff(buildXipRom(fontFiles))
        val badExt = extBin.copyOf().also { it[it.size - 20] = (it[it.size - 20].toInt() xor 0xFF).toByte() }
        val r1 = ZuneFirmwareFonts.extract(folder.newFolder()) { badExt.inputStream() }
        assertTrue("Expected InvalidFirmware, got $r1", r1 is ZuneFirmwareFonts.Result.InvalidFirmware)

        val cab = buildCab(listOf("EXT.bin" to extBin), CabCompress.NONE)
        val badCab = cab.copyOf().also { it[it.size - 10] = (it[it.size - 10].toInt() xor 0x55).toByte() }
        val r2 = ZuneFirmwareFonts.extract(folder.newFolder()) { badCab.inputStream() }
        assertTrue("Expected InvalidFirmware, got $r2", r2 is ZuneFirmwareFonts.Result.InvalidFirmware)
    }

    @Test
    fun reportsMissingFontsWhenNotAllSixArePresent() {
        val partial = syntheticZegoeFonts().toMutableMap().apply { remove("ZegoeUI_Blk.ttf") }
        val extBin = buildB000ff(buildXipRom(partial))
        val result = ZuneFirmwareFonts.extract(folder.newFolder()) { extBin.inputStream() }
        assertTrue("Expected MissingFonts, got $result", result is ZuneFirmwareFonts.Result.MissingFonts)
        result as ZuneFirmwareFonts.Result.MissingFonts
        assertEquals(listOf("ZegoeUI_Blk.ttf"), result.missing)
    }

    @Test
    fun rejectsNonFirmwareAndUnreadableStreams() {
        val notFw = ZuneFirmwareFonts.extract(folder.newFolder()) { "hello world".toByteArray().inputStream() }
        assertTrue(notFw is ZuneFirmwareFonts.Result.InvalidFirmware)

        val missing = ZuneFirmwareFonts.extract(folder.newFolder()) { null }
        assertEquals(ZuneFirmwareFonts.Result.Unreadable, missing)
    }

    @Test
    fun recognizesKnownFinalFirmwareHashesAndFormatsStatuses() {
        assertEquals(
            "4.5.114 (PavoBaseline.cab)",
            ZuneFirmwareFonts.knownVersionFor(ZuneFirmwareFonts.EXPECTED_CAB_SHA256),
        )
        assertEquals(
            "4.5.114 (EXT.bin)",
            ZuneFirmwareFonts.knownVersionFor(ZuneFirmwareFonts.EXPECTED_EXT_SHA256),
        )
        assertEquals(
            "4.5.109 (PavoBaseline.cab)",
            ZuneFirmwareFonts.knownVersionFor(ZuneFirmwareFonts.KNOWN_45109_CAB_SHA256),
        )
        assertNull(ZuneFirmwareFonts.knownVersionFor("0".repeat(64)))

        val verifiedFonts = ZuneFirmwareFonts.ExpectedFonts.associate { e ->
            e.slot to ZuneFirmwareFonts.ExtractedFont(e.slot, e.fileName, ByteArray(0), e.sha256, hashMatches = true)
        }
        assertTrue(
            formatFirmwareImportSuccess(
                ZuneFirmwareFonts.Result.Ready(ZuneFirmwareFonts.EXPECTED_CAB_SHA256, "4.5.114 (PavoBaseline.cab)", verifiedFonts),
            ).contains("sha-256 verified"),
        )
        assertTrue(
            formatFirmwareImportSuccess(
                ZuneFirmwareFonts.Result.Ready("abcdef0123456789".repeat(4), null, verifiedFonts),
            ).contains("asset sha-256 verified"),
        )
        val unverifiedFonts = ZuneFirmwareFonts.ExpectedFonts.associate { e ->
            e.slot to ZuneFirmwareFonts.ExtractedFont(e.slot, e.fileName, ByteArray(0), e.sha256, hashMatches = false)
        }
        assertTrue(
            formatFirmwareImportSuccess(
                ZuneFirmwareFonts.Result.Ready("abcdef0123456789".repeat(4), null, unverifiedFonts),
            ).contains("did not match 4.5.114"),
        )
    }

    @Test
    fun rejectsZeroLengthAndOverlappingB000ffRecords() {
        val imgStart = 0x01790000
        // Zero-length non-terminator record (non-zero addr, length=0, csum=0).
        val zeroRec = ByteArrayOutputStream().apply {
            write("B000FF\n".toByteArray(Charsets.US_ASCII))
            writeIntLE(this, imgStart)
            writeIntLE(this, 4096)
            writeIntLE(this, imgStart)
            writeIntLE(this, 0)
            writeIntLE(this, 0)
            writeIntLE(this, 0); writeIntLE(this, 0); writeIntLE(this, 0)
        }.toByteArray()
        val rZero = ZuneFirmwareFonts.extract(folder.newFolder()) { zeroRec.inputStream() }
        assertTrue("Expected InvalidFirmware for zero-length record, got $rZero", rZero is ZuneFirmwareFonts.Result.InvalidFirmware)

        // Two overlapping records: [0, 16) and [8, 24).
        val payload = ByteArray(16) { 1 }
        val overlapRec = ByteArrayOutputStream().apply {
            write("B000FF\n".toByteArray(Charsets.US_ASCII))
            writeIntLE(this, imgStart)
            writeIntLE(this, 4096)
            writeIntLE(this, imgStart); writeIntLE(this, 16); writeIntLE(this, 16); write(payload)
            writeIntLE(this, imgStart + 8); writeIntLE(this, 16); writeIntLE(this, 16); write(payload)
            writeIntLE(this, 0); writeIntLE(this, 0); writeIntLE(this, 0)
        }.toByteArray()
        val rOverlap = ZuneFirmwareFonts.extract(folder.newFolder()) { overlapRec.inputStream() }
        assertTrue("Expected InvalidFirmware for overlapping records, got $rOverlap", rOverlap is ZuneFirmwareFonts.Result.InvalidFirmware)
    }

    @Test
    fun rejectsOversizedCabEntryAndReturnsUnreadableWhenWorkDirCannotBeUsed() {
        val fontFiles = syntheticZegoeFonts()
        val extBin = buildB000ff(buildXipRom(fontFiles))
        val cabFile = folder.newFile("limit.cab").apply {
            writeBytes(buildCab(listOf("EXT.bin" to extBin), CabCompress.NONE))
        }
        var threw = false
        try {
            CabReader.extractFirst(cabFile, { it.name == "EXT.bin" }, ByteArrayOutputStream(), maxBytes = 128)
        } catch (_: FirmwareFormatException) {
            threw = true
        }
        assertTrue("Expected FirmwareFormatException when CAB entry exceeds maxBytes", threw)

        // Passing a regular file as workDir makes temp-file creation throw IOException -> Unreadable.
        val notADir = folder.newFile("not-a-dir")
        assertEquals(ZuneFirmwareFonts.Result.Unreadable, ZuneFirmwareFonts.extract(notADir) { extBin.inputStream() })
    }

    @Test
    fun deduplicatesCaseVariantRomEntriesAndCapsTotalExtractedBytes() {
        val fontFiles = syntheticZegoeFonts().toMutableMap()
        fontFiles["ZEGOEUI_L.TTF"] = fontFiles.getValue("ZegoeUI_L.ttf")
        val romFile = folder.newFile("dup.nb0").apply { writeBytes(buildXipRom(fontFiles)) }
        val extracted = WinCeRom.extractFiles(romFile, maxTotalBytes = 1024 * 1024) { it.equals("zegoeui_l.ttf", ignoreCase = true) }
        assertEquals("Duplicate case variants should only be extracted once", 1, extracted.size)

        var threw = false
        try {
            WinCeRom.extractFiles(romFile, maxTotalBytes = 100) { it.endsWith(".ttf", ignoreCase = true) }
        } catch (_: FirmwareFormatException) {
            threw = true
        }
        assertTrue("Expected FirmwareFormatException when total extracted bytes exceed cap", threw)
    }

    @Test
    fun verifiesRealZuneHdFirmwareWhenPathIsProvidedViaSystemProperty() {
        // Optional local verification hook (no copyrighted files live in the repo).
        val path = System.getProperty("gemstone.test.zuneFirmwarePath")
            ?: System.getenv("GEMSTONE_TEST_ZUNE_FIRMWARE")
            ?: return
        val file = File(path)
        assertTrue("Provided firmware file does not exist: $path", file.isFile)
        val result = ZuneFirmwareFonts.extract(folder.newFolder("real-fw")) { file.inputStream() }
        assertTrue("Expected Ready from real firmware, got $result", result is ZuneFirmwareFonts.Result.Ready)
        result as ZuneFirmwareFonts.Result.Ready
        assertEquals("4.5.114 (PavoBaseline.cab)", result.matchedVersion)
        assertEquals(ZuneFirmwareFonts.EXPECTED_CAB_SHA256, result.firmwareSha256)
        assertTrue("Every extracted font and chrome hash must match 4.5.114", result.allFontHashesMatch)
        assertEquals(6, result.fonts.size)
        for (expected in ZuneFirmwareFonts.ExpectedFonts) {
            val got = result.fonts.getValue(expected.slot)
            assertEquals(expected.sha256, got.sha256)
            val info = FontFile.read(got.bytes)!!
            assertTrue("Unexpected family: ${info.family}", info.family.startsWith("Zegoe UI"))
        }
        assertEquals(2, result.fallbackFonts.size)
        for (expected in ZuneFirmwareFonts.ExpectedFallbackFonts) {
            val got = result.fallbackFonts.single { it.key == expected.key }
            assertEquals(expected.sha256, got.sha256)
            assertTrue(got.hashMatches)
            assertTrue(FontFile.read(got.bytes) != null)
        }
        assertEquals(3, result.chrome.size)
        for (asset in FirmwareChromeAsset.entries) {
            val got = result.chrome.getValue(asset)
            assertEquals(asset.sha256, got.sha256)
            assertTrue(got.hashMatches)
            assertTrue(XuizReader.isPng(got.bytes))
        }
    }

    @Test
    fun extractsCjkFallbacksAndSkinGlowChromeFromSyntheticCab() {
        val extFonts = syntheticZegoeFonts() + mapOf(
            "MeiryoForZune.ttf" to TestFonts.font("Meiryo", "Regular"),
            "MalgunForZune.ttf" to TestFonts.font("Malgun Gothic", "Regular"),
        )
        val extBin = buildB000ff(buildXipRom(extFonts))
        val fakePng = fakePng(16, 16)
        val skinGem = buildXuiz(
            FirmwareChromeAsset.entries.associate { it.skinPath to (fakePng + it.ordinal.toByte()) },
        )
        val nkBin = buildB000ff(buildXipRom(mapOf("skin_default.gem" to skinGem)))
        val cab = buildCab(
            entries = listOf("NK.bin" to nkBin, "EXT.bin" to extBin),
            compress = CabCompress.NONE,
        )

        val result = ZuneFirmwareFonts.extract(folder.newFolder("work-full")) { cab.inputStream() }
        assertTrue("Expected Ready, got $result", result is ZuneFirmwareFonts.Result.Ready)
        result as ZuneFirmwareFonts.Result.Ready
        assertEquals(6, result.fonts.size)
        assertEquals(listOf("ja", "ko"), result.fallbackFonts.map { it.key })
        assertEquals(FirmwareChromeAsset.entries.toSet(), result.chrome.keys)
        for (asset in FirmwareChromeAsset.entries) {
            assertArrayEquals(fakePng + asset.ordinal.toByte(), result.chrome.getValue(asset).bytes)
        }
        val status = formatFirmwareImportSuccess(result)
        assertTrue("Status should name all extracted groups: $status", status.contains("6 fonts, 2 cjk fallbacks and 3 glow textures"))
    }

    @Test
    fun rejectsDuplicateCabOutputStreamsAndOversizedPngDimensions() {
        val extFonts = syntheticZegoeFonts()
        val extBin = buildB000ff(buildXipRom(extFonts))
        // Duplicate EXT.bin entries in one CAB: ZuneFirmwareFonts extracts only the first cleanly,
        // while CabReader refuses binding the same OutputStream twice.
        val dupCab = buildCab(
            entries = listOf("EXT.bin" to extBin, "EXT.bin" to "junk".toByteArray()),
            compress = CabCompress.NONE,
        )
        val result = ZuneFirmwareFonts.extract(folder.newFolder("work-dup")) { dupCab.inputStream() }
        assertTrue("Expected Ready from first EXT.bin, got $result", result is ZuneFirmwareFonts.Result.Ready)

        val dupCabFile = folder.newFile("dup.cab").apply { writeBytes(dupCab) }
        val sharedOut = ByteArrayOutputStream()
        var threwDup = false
        try {
            CabReader.extractMatching(dupCabFile) { sharedOut }
        } catch (_: FirmwareFormatException) {
            threwDup = true
        }
        assertTrue("CabReader must reject duplicate OutputStream bindings", threwDup)

        assertTrue(XuizReader.isPng(fakePng(64, 64)))
        assertFalse("16384x16384 PNG bomb must be rejected", XuizReader.isPng(fakePng(16384, 16384)))
        assertFalse("Zero-dimension PNG must be rejected", XuizReader.isPng(fakePng(0, 16)))
    }

    private fun fakePng(width: Int, height: Int): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
        writeIntBE(out, 13) // IHDR length
        out.write("IHDR".toByteArray(Charsets.US_ASCII))
        writeIntBE(out, width)
        writeIntBE(out, height)
        out.write(ByteArray(5)) // remaining IHDR bytes
        return out.toByteArray()
    }

    @Test
    fun xuizReaderValidatesBoundsAndDeduplicatesCaseVariants() {
        val valid = buildXuiz(
            linkedMapOf(
                "images\\star.png" to byteArrayOf(1, 2, 3),
                "IMAGES\\STAR.PNG" to byteArrayOf(4, 5, 6),
            ),
        )
        val extracted = XuizReader.extractEntries(valid) { it.equals("images\\star.png", ignoreCase = true) }
        assertEquals(1, extracted.size)
        assertArrayEquals(byteArrayOf(1, 2, 3), extracted.values.single())

        var threwBadMagic = false
        try {
            XuizReader.extractEntries("NOPE".toByteArray() + ByteArray(32)) { true }
        } catch (_: FirmwareFormatException) {
            threwBadMagic = true
        }
        assertTrue(threwBadMagic)

        var threwCap = false
        try {
            XuizReader.extractEntries(valid, maxTotalBytes = 2) { true }
        } catch (_: FirmwareFormatException) {
            threwCap = true
        }
        assertTrue(threwCap)
    }

    private fun buildXuiz(entries: Map<String, ByteArray>): ByteArray {
        val table = ByteArrayOutputStream()
        val data = ByteArrayOutputStream()
        for ((name, payload) in entries) {
            val offset = data.size()
            data.write(payload)
            writeIntBE(table, payload.size)
            writeIntBE(table, offset)
            table.write(name.length)
            table.write(name.toByteArray(Charsets.UTF_16BE))
        }
        val tableBytes = table.toByteArray()
        val dataBytes = data.toByteArray()
        val total = 22 + tableBytes.size + dataBytes.size
        val out = ByteArrayOutputStream(total)
        out.write("XUIZ".toByteArray(Charsets.US_ASCII))
        writeIntBE(out, 1)
        writeIntBE(out, total)
        writeIntBE(out, 0)
        writeIntBE(out, tableBytes.size)
        out.write((entries.size ushr 8) and 0xFF)
        out.write(entries.size and 0xFF)
        out.write(tableBytes)
        out.write(dataBytes)
        return out.toByteArray()
    }

    private fun writeIntBE(out: ByteArrayOutputStream, v: Int) {
        out.write((v ushr 24) and 0xFF)
        out.write((v ushr 16) and 0xFF)
        out.write((v ushr 8) and 0xFF)
        out.write(v and 0xFF)
    }

    @Test
    fun verifiesRealZuneHdExtBinWhenPathIsProvidedViaSystemProperty() {
        val path = System.getProperty("gemstone.test.zuneExtPath")
            ?: System.getenv("GEMSTONE_TEST_ZUNE_EXT")
            ?: return
        val file = File(path)
        assertTrue("Provided EXT.bin file does not exist: $path", file.isFile)
        val result = ZuneFirmwareFonts.extract(folder.newFolder("real-ext")) { file.inputStream() }
        assertTrue("Expected Ready from real EXT.bin, got $result", result is ZuneFirmwareFonts.Result.Ready)
        result as ZuneFirmwareFonts.Result.Ready
        assertEquals("4.5.114 (EXT.bin)", result.matchedVersion)
        assertEquals(ZuneFirmwareFonts.EXPECTED_EXT_SHA256, result.firmwareSha256)
        assertTrue("Every extracted font hash must match 4.5.114", result.allFontHashesMatch)
        assertEquals(6, result.fonts.size)
    }

    @Test
    fun lzxDecoderHandlesVerbatimBlockAndIntelE8Reversal() {
        // Construct a single LZX:16 frame with Intel E8 enabled (filesize = 1000) and one verbatim
        // block emitting 16 literal bytes containing an E8 instruction at offset 0.
        // At curPos=0, absOff=100 -> relOff = 100 - 0 = 100 (0x64,0x00,0x00,0x00).
        // Let's put E8 at offset 2: curPos=2, absOff=102 -> relOff = 102 - 2 = 100.
        val payload = byteArrayOf(
            0x41, 0x42, // 'A', 'B'
            0xE8.toByte(), 102, 0, 0, 0, // E8 + absOff=102 at curPos=2 -> relOff=100
            0x43, 0x44, 0x45, 0x46, 0x47, 0x48, 0x49, 0x4A, 0x4B, 0x4C, 0x4D,
        )
        // Build a minimal verbatim block where all 256 literal symbols have code length 8 (canonical
        // code for byte b is simply b itself!), all remaining main symbols have length 0, and all
        // secondary length symbols have length 0.
        val bits = BitWriter16()
        bits.write(1, 1) // intelE8 = true
        bits.write(1000, 32) // intelFileSize = 1000
        bits.write(1, 3) // blockType = VERBATIM
        bits.write(payload.size, 24) // blockLength

        // First pretree (for literals 0..255):
        // We want every literal 0..255 to get length 8 -> delta symbol = (0 - 8 + 17) = 9 (since oldLen=0).
        // Give pretree symbol 9 length 1 (code 0), symbol 19 length 1 (code 1)? Even simpler:
        // Use pretree with symbol 9 -> code length 1 (code 0) and emit 256 literal 0-bits!
        // Pretree has 20 4-bit lengths: only symbol 9 has length 1 (single-symbol valid canonical code 0).
        for (s in 0 until 20) bits.write(if (s == 9) 1 else 0, 4)
        repeat(256) { bits.write(0, 1) } // 256 x symbol 9 -> mainLengths[0..255] = 8

        // Second pretree (for match symbols 256..511, count = 32*8 = 256 for window=16):
        // All 256 symbols keep length 0 -> use symbol 0 (code length 1, code 0) x 256.
        for (s in 0 until 20) bits.write(if (s == 0) 1 else 0, 4)
        repeat(256) { bits.write(0, 1) }

        // Length tree pretree (249 symbols all length 0):
        for (s in 0 until 20) bits.write(if (s == 0) 1 else 0, 4)
        repeat(249) { bits.write(0, 1) }

        // Emit payload bytes as 8-bit canonical symbols!
        for (b in payload) bits.write(b.toInt() and 0xFF, 8)
        val compressed = bits.toByteArray()

        val decoder = LzxDecoder(16)
        val out = ByteArray(payload.size)
        decoder.decodeFrame(compressed, compressed.size, out, payload.size)

        val expected = payload.copyOf()
        expected[3] = 100 // 102 - curPos(2)
        assertArrayEquals(expected, out)
    }

    /** MSB-first 16-bit LE bitstream writer matching LZX format for unit tests. */
    private class BitWriter16 {
        private val out = ByteArrayOutputStream()
        private var cur = 0
        private var count = 0

        fun write(value: Int, numBits: Int) {
            for (i in numBits - 1 downTo 0) {
                cur = (cur shl 1) or ((value ushr i) and 1)
                count++
                if (count == 16) {
                    out.write(cur and 0xFF)
                    out.write((cur ushr 8) and 0xFF)
                    cur = 0
                    count = 0
                }
            }
        }

        fun toByteArray(): ByteArray {
            if (count > 0) {
                val padded = cur shl (16 - count)
                out.write(padded and 0xFF)
                out.write((padded ushr 8) and 0xFF)
                cur = 0
                count = 0
            }
            return out.toByteArray()
        }
    }

    private fun syntheticZegoeFonts(): Map<String, ByteArray> = linkedMapOf(
        "ZegoeUI_L.ttf" to TestFonts.font("Zegoe UI Light", "Regular", unitsPerEm = 2048, windowsAscent = 2210),
        "ZegoeUI_SL.ttf" to TestFonts.font("Zegoe UI SemiLight", "Regular", unitsPerEm = 2048, windowsAscent = 2210),
        "ZegoeUI.ttf" to TestFonts.font("Zegoe UI", "Regular", unitsPerEm = 2048, windowsAscent = 2210),
        "ZegoeUI_SB.ttf" to TestFonts.font("Zegoe UI Semibold", "Regular", unitsPerEm = 2048, windowsAscent = 2210),
        "ZegoeUI_B.ttf" to TestFonts.font("Zegoe UI Bold", "Bold", unitsPerEm = 2048, windowsAscent = 2210),
        "ZegoeUI_Blk.ttf" to TestFonts.font("Zegoe UI Black", "Regular", unitsPerEm = 2048, windowsAscent = 2210),
    )

    /** Builds a minimal valid Windows CE XIP ROM (NB0) image with ECEC, ROMHDR, and FILESentry entries. */
    private fun buildXipRom(files: Map<String, ByteArray>): ByteArray {
        val vaBase = 0x81790000L
        val romHdrOff = 0x100
        val filesTableOff = romHdrOff + 84
        val dataStart = filesTableOff + files.size * 28

        val namesAndPayloads = ByteArrayOutputStream()
        val entries = ArrayList<Triple<Long, Long, Int>>() // (nameOff, loadOff, size)
        for ((name, bytes) in files) {
            val nameOff = dataStart + namesAndPayloads.size()
            namesAndPayloads.write(name.toByteArray(Charsets.US_ASCII))
            namesAndPayloads.write(0)
            while ((dataStart + namesAndPayloads.size()) % 4 != 0) namesAndPayloads.write(0)
            val loadOff = dataStart + namesAndPayloads.size()
            namesAndPayloads.write(bytes)
            while ((dataStart + namesAndPayloads.size()) % 4 != 0) namesAndPayloads.write(0)
            entries += Triple(nameOff.toLong(), loadOff.toLong(), bytes.size)
        }

        val totalSize = dataStart + namesAndPayloads.size()
        val img = ByteArray(totalSize)
        // ECEC at 0x40
        "ECEC".toByteArray(Charsets.US_ASCII).copyInto(img, 0x40)
        putIntLE(img, 0x44, (vaBase + romHdrOff).toInt())
        putIntLE(img, 0x48, romHdrOff)
        // ROMHDR at romHdrOff: nummods=0 (at +16), numfiles=files.size (at +48)
        putIntLE(img, romHdrOff + 16, 0)
        putIntLE(img, romHdrOff + 48, files.size)
        // FILESentry array
        entries.forEachIndexed { idx, (nameOff, loadOff, size) ->
            val base = filesTableOff + idx * 28
            putIntLE(img, base + 0, 0x0007) // attr
            putIntLE(img, base + 12, size) // realSize
            putIntLE(img, base + 16, size) // compSize (uncompressed)
            putIntLE(img, base + 20, (vaBase + nameOff).toInt())
            putIntLE(img, base + 24, (vaBase + loadOff).toInt())
        }
        namesAndPayloads.toByteArray().copyInto(img, dataStart)
        return img
    }

    /** Wraps a flat ROM image into a Windows CE `B000FF\n` sparse binary split across multiple records. */
    private fun buildB000ff(nb0: ByteArray): ByteArray {
        val imgStart = 0x01790000
        val out = ByteArrayOutputStream()
        out.write("B000FF\n".toByteArray(Charsets.US_ASCII))
        writeIntLE(out, imgStart)
        writeIntLE(out, nb0.size)

        var off = 0
        val chunkSize = 1024
        while (off < nb0.size) {
            val len = minOf(chunkSize, nb0.size - off)
            var sum = 0L
            for (i in off until off + len) sum += nb0[i].toInt() and 0xFF
            writeIntLE(out, imgStart + off)
            writeIntLE(out, len)
            writeIntLE(out, (sum and 0xFFFFFFFFL).toInt())
            out.write(nb0, off, len)
            off += len
        }
        // End record: addr=0, entry=0, csum=0
        writeIntLE(out, 0)
        writeIntLE(out, 0)
        writeIntLE(out, 0)
        return out.toByteArray()
    }

    private enum class CabCompress { NONE, MSZIP, LZX16_UNCOMPRESSED }

    /** Builds a valid single-folder Microsoft Cabinet archive with CFDATA checksums. */
    private fun buildCab(entries: List<Pair<String, ByteArray>>, compress: CabCompress): ByteArray {
        val solid = ByteArrayOutputStream()
        val offsets = ArrayList<Int>()
        for ((_, data) in entries) {
            offsets += solid.size()
            solid.write(data)
        }
        val raw = solid.toByteArray()

        val blocks = ArrayList<Pair<ByteArray, Int>>() // (compressedBytes, uncompLen)
        var pos = 0
        var firstLzx = true
        while (pos < raw.size) {
            val len = minOf(32768, raw.size - pos)
            val slice = raw.copyOfRange(pos, pos + len)
            val comp = when (compress) {
                CabCompress.NONE -> slice
                CabCompress.MSZIP -> {
                    val deflater = Deflater(Deflater.DEFAULT_COMPRESSION, true)
                    deflater.setInput(slice)
                    deflater.finish()
                    val buf = ByteArray(len + 1024)
                    val n = deflater.deflate(buf)
                    deflater.end()
                    byteArrayOf('C'.code.toByte(), 'K'.code.toByte()) + buf.copyOf(n)
                }
                CabCompress.LZX16_UNCOMPRESSED -> {
                    // Encode one valid LZX uncompressed block (type 3) per 32 KiB frame.
                    val b = ByteArrayOutputStream()
                    // Bitstream: [optional 1-bit E8=0] + 3-bit blockType=3 (011) + 24-bit blockLength
                    // -> 28 bits (first frame) or 27 bits (subsequent frames) -> padded to 32 bits (two 16-bit LE words).
                    val bits = if (firstLzx) {
                        firstLzx = false
                        (0 shl 31) or (3 shl 28) or (len shl 4)
                    } else {
                        (3 shl 29) or (len shl 5)
                    }
                    val w0 = (bits ushr 16) and 0xFFFF
                    val w1 = bits and 0xFFFF
                    writeShortLE(b, w0)
                    writeShortLE(b, w1)
                    // r0, r1, r2 (32-bit LE each)
                    writeIntLE(b, 1)
                    writeIntLE(b, 1)
                    writeIntLE(b, 1)
                    b.write(slice)
                    if ((len and 1) != 0) b.write(0)
                    b.toByteArray()
                }
            }
            blocks += comp to len
            pos += len
        }

        val cFiles = entries.size
        val cFolders = 1
        val headerSize = 36
        val folderSize = 8
        val coffFiles = headerSize + folderSize
        val fileEntriesBytes = ByteArrayOutputStream()
        entries.forEachIndexed { idx, (name, data) ->
            writeIntLE(fileEntriesBytes, data.size)
            writeIntLE(fileEntriesBytes, offsets[idx])
            writeShortLE(fileEntriesBytes, 0) // iFolder
            writeShortLE(fileEntriesBytes, 0) // date
            writeShortLE(fileEntriesBytes, 0) // time
            writeShortLE(fileEntriesBytes, 0x20) // attribs
            fileEntriesBytes.write(name.toByteArray(Charsets.US_ASCII))
            fileEntriesBytes.write(0)
        }
        val fileTable = fileEntriesBytes.toByteArray()
        val dataOffset = coffFiles + fileTable.size

        val dataBytes = ByteArrayOutputStream()
        for ((comp, uncompLen) in blocks) {
            val hdr = ByteArray(8)
            putShortLE(hdr, 4, comp.size)
            putShortLE(hdr, 6, uncompLen)
            val csum = CabReader.computeChecksum(hdr, comp, comp.size)
            putIntLE(hdr, 0, csum)
            dataBytes.write(hdr)
            dataBytes.write(comp)
        }
        val cfData = dataBytes.toByteArray()
        val cbCabinet = dataOffset + cfData.size

        val cab = ByteArrayOutputStream()
        cab.write("MSCF".toByteArray(Charsets.US_ASCII))
        writeIntLE(cab, 0)
        writeIntLE(cab, cbCabinet)
        writeIntLE(cab, 0)
        writeIntLE(cab, coffFiles)
        writeIntLE(cab, 0)
        cab.write(3) // versionMinor
        cab.write(1) // versionMajor
        writeShortLE(cab, cFolders)
        writeShortLE(cab, cFiles)
        writeShortLE(cab, 0) // flags
        writeShortLE(cab, 0) // setID
        writeShortLE(cab, 0) // iCabinet
        // CFFOLDER
        writeIntLE(cab, dataOffset)
        writeShortLE(cab, blocks.size)
        val typeCompress = when (compress) {
            CabCompress.NONE -> 0x0000
            CabCompress.MSZIP -> 0x0001
            CabCompress.LZX16_UNCOMPRESSED -> 0x1003
        }
        writeShortLE(cab, typeCompress)
        cab.write(fileTable)
        cab.write(cfData)
        return cab.toByteArray()
    }

    private fun putShortLE(b: ByteArray, off: Int, v: Int) {
        b[off] = v.toByte()
        b[off + 1] = (v ushr 8).toByte()
    }

    private fun putIntLE(b: ByteArray, off: Int, v: Int) {
        b[off] = v.toByte()
        b[off + 1] = (v ushr 8).toByte()
        b[off + 2] = (v ushr 16).toByte()
        b[off + 3] = (v ushr 24).toByte()
    }

    private fun writeShortLE(out: ByteArrayOutputStream, v: Int) {
        out.write(v and 0xFF)
        out.write((v ushr 8) and 0xFF)
    }

    private fun writeIntLE(out: ByteArrayOutputStream, v: Int) {
        out.write(v and 0xFF)
        out.write((v ushr 8) and 0xFF)
        out.write((v ushr 16) and 0xFF)
        out.write((v ushr 24) and 0xFF)
    }
}
