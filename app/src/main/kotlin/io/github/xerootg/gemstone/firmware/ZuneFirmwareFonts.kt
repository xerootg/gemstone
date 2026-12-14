package io.github.xerootg.gemstone.firmware

import io.github.xerootg.gemstone.ui.FaceSlot
import io.github.xerootg.gemstone.ui.FontFile
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.DigestOutputStream
import java.security.MessageDigest

/**
 * Extracts and hashes the six UI TrueType fonts from a user-supplied Zune HD firmware package
 * (`PavoBaseline.cab` or an extracted `EXT.bin` / NB0 ROM image).
 *
 * Expected hashes are for the final Zune HD firmware (4.5.114). The input file and every
 * extracted font are SHA-256 hashed so the caller can report verification status clearly.
 */
object ZuneFirmwareFonts {
    /** Final Zune HD firmware version string. */
    const val EXPECTED_VERSION = "4.5.114"

    /** Expected SHA-256 hashes of the final Zune HD 4.5.114 firmware containers. */
    const val EXPECTED_CAB_NAME = "PavoBaseline.cab"
    const val EXPECTED_CAB_SHA256 = "f674a79af0db514aa934e4a630ee385f0445f9fab33bfe632da328fe55fd1702"
    const val EXPECTED_EXT_NAME = "EXT.bin"
    const val EXPECTED_EXT_SHA256 = "c2255daab91fbf013a0dd615da6ebb52865de511910e57a1700514b123821b63"

    /** Earlier Zune HD 4.5.109 `PavoBaseline.cab` SHA-256, also recognized if supplied. */
    const val KNOWN_45109_CAB_SHA256 = "d6f7f7587845a321f86d1c7df641fb020201c7788666b05d7f74af8c69420cb1"

    /** One expected UI font inside the Zune HD firmware's `EXT.bin` ROM image. */
    data class ExpectedFont(
        val slot: FaceSlot,
        val fileName: String,
        val sha256: String,
    )

    /** The six Zune HD UI weights in slot order, with their 4.5.114 SHA-256 digests. */
    val ExpectedFonts: List<ExpectedFont> = listOf(
        ExpectedFont(FaceSlot.Light, "ZegoeUI_L.ttf", "a216022d5a70fbe347c04b1d5632fa85233e2acbb1f21fc1126519aeee1c6a7f"),
        ExpectedFont(FaceSlot.SemiLight, "ZegoeUI_SL.ttf", "e3b170f9031d8a1341542e85d5750b7c5f4614df6a2992843b7b8f7692f2b415"),
        ExpectedFont(FaceSlot.Regular, "ZegoeUI.ttf", "6a734695a90df66872a87bbfa79282e7743d6492994be11cba78dcd006634e9c"),
        ExpectedFont(FaceSlot.SemiBold, "ZegoeUI_SB.ttf", "848335ad57e411d47a158f4951c969e274dd492b1d51bb741a7eb6431a18a166"),
        ExpectedFont(FaceSlot.Bold, "ZegoeUI_B.ttf", "5457469876cdef7c00135030963adbdc12e64b89f5a255dd5260d44e36fe21d0"),
        ExpectedFont(FaceSlot.Black, "ZegoeUI_Blk.ttf", "bf8fce3dad05c6cf3ceefaebddfcb45f05cc19daf93f16a5c04d08cb0a0bf094"),
    )

    /** One font extracted from a firmware file, with its measured SHA-256 digest. */
    class ExtractedFont(
        val slot: FaceSlot,
        val fileName: String,
        val bytes: ByteArray,
        val sha256: String,
        val hashMatches: Boolean,
    )

    /** Outcome of reading a firmware file. */
    sealed class Result {
        /** The input could not be opened, read, or exceeded the size cap. */
        data object Unreadable : Result()

        /** The input is not a recognized Zune HD firmware package or is corrupt. */
        data class InvalidFirmware(val sha256: String, val reason: String) : Result()

        /** The ROM opened, but one or more of the six UI fonts were missing or invalid. */
        data class MissingFonts(val sha256: String, val missing: List<String>) : Result()

        /** All six UI fonts were extracted and validated as single TrueType faces. */
        data class Ready(
            val firmwareSha256: String,
            val matchedVersion: String?,
            val fonts: Map<FaceSlot, ExtractedFont>,
        ) : Result() {
            val allFontHashesMatch: Boolean get() = fonts.values.all { it.hashMatches }
        }
    }

    /**
     * Reads a Zune HD firmware file from [source], using [workDir] for temporary extraction files
     * (all removed before returning).
     */
    fun extract(workDir: File, source: () -> InputStream?): Result {
        var inputFile: File? = null
        var romFile: File? = null
        try {
            workDir.mkdirs()
            val copied = File.createTempFile("zune-fw-in-", ".tmp", workDir)
            inputFile = copied
            val firmwareSha256 = copyAndHash(source, copied) ?: return Result.Unreadable
            val matchedVersion = knownVersionFor(firmwareSha256)

            val targetRom = when {
                CabReader.isCabinet(copied) -> {
                    val extracted = File.createTempFile("zune-fw-ext-", ".bin", workDir)
                    romFile = extracted
                    val entry = try {
                        extracted.outputStream().buffered().use { out ->
                            CabReader.extractFirst(
                                copied,
                                { it.name.equals(EXPECTED_EXT_NAME, ignoreCase = true) },
                                out,
                                maxBytes = MAX_FIRMWARE_BYTES,
                            )
                        }
                    } catch (e: FirmwareFormatException) {
                        return Result.InvalidFirmware(firmwareSha256, e.message ?: "corrupt cab archive")
                    }
                    if (entry == null) {
                        return Result.InvalidFirmware(firmwareSha256, "no $EXPECTED_EXT_NAME inside cab archive")
                    }
                    extracted
                }
                WinCeRom.isRomImage(copied) -> copied
                else -> return Result.InvalidFirmware(firmwareSha256, "not a cabinet or windows ce rom image")
            }

            val wantedNames = ExpectedFonts.map { it.fileName.lowercase() }.toSet()
            val rawFiles = try {
                WinCeRom.extractFiles(targetRom, maxTotalBytes = MAX_EXTRACTED_FONTS_BYTES) { it.lowercase() in wantedNames }
            } catch (e: FirmwareFormatException) {
                return Result.InvalidFirmware(firmwareSha256, e.message ?: "corrupt rom image")
            }

            val byLowerName = rawFiles.entries.associate { (k, v) -> k.lowercase() to v }
            val missing = ArrayList<String>()
            val extracted = LinkedHashMap<FaceSlot, ExtractedFont>()
            for (expected in ExpectedFonts) {
                val bytes = byLowerName[expected.fileName.lowercase()]
                if (bytes == null || FontFile.read(bytes) == null) {
                    missing += expected.fileName
                    continue
                }
                val digest = sha256Hex(bytes)
                extracted[expected.slot] = ExtractedFont(
                    slot = expected.slot,
                    fileName = expected.fileName,
                    bytes = bytes,
                    sha256 = digest,
                    hashMatches = digest == expected.sha256,
                )
            }
            if (missing.isNotEmpty()) {
                return Result.MissingFonts(firmwareSha256, missing)
            }
            return Result.Ready(firmwareSha256, matchedVersion, extracted)
        } catch (_: IOException) {
            return Result.Unreadable
        } catch (_: SecurityException) {
            return Result.Unreadable
        } finally {
            inputFile?.delete()
            romFile?.delete()
        }
    }

    internal fun knownVersionFor(sha256: String): String? = when (sha256) {
        EXPECTED_CAB_SHA256 -> "$EXPECTED_VERSION ($EXPECTED_CAB_NAME)"
        EXPECTED_EXT_SHA256 -> "$EXPECTED_VERSION ($EXPECTED_EXT_NAME)"
        KNOWN_45109_CAB_SHA256 -> "4.5.109 ($EXPECTED_CAB_NAME)"
        else -> null
    }

    internal fun sha256Hex(bytes: ByteArray): String =
        toHex(MessageDigest.getInstance("SHA-256").digest(bytes))

    private fun copyAndHash(source: () -> InputStream?, dest: File): String? {
        val stream = source() ?: return null
        val digest = MessageDigest.getInstance("SHA-256")
        stream.use { input ->
            DigestOutputStream(dest.outputStream().buffered(), digest).use { out ->
                val chunk = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    val read = input.read(chunk)
                    if (read < 0) break
                    total += read
                    if (total > MAX_FIRMWARE_BYTES) return null
                    out.write(chunk, 0, read)
                }
                if (total == 0L) return null
            }
        }
        return toHex(digest.digest())
    }

    private fun toHex(bytes: ByteArray): String {
        val chars = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            chars[i * 2] = HEX[v ushr 4]
            chars[i * 2 + 1] = HEX[v and 0x0F]
        }
        return String(chars)
    }

    private val HEX = "0123456789abcdef".toCharArray()

    /** Cap user-selected firmware files at 64 MiB (`PavoBaseline.cab` is 28 MiB, `EXT.bin` is 39 MiB). */
    private const val MAX_FIRMWARE_BYTES = 64L * 1024 * 1024

    /** Cap total extracted UI font bytes from a ROM (the six Zune HD UI fonts total ~224 KiB). */
    private const val MAX_EXTRACTED_FONTS_BYTES = 4L * 1024 * 1024
}
