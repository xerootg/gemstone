package io.github.xerootg.gemstone.firmware

import io.github.xerootg.gemstone.ui.FaceSlot
import io.github.xerootg.gemstone.ui.FontFile
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.util.Locale

/**
 * Soft feathered textures from `NK.bin → skin_default.gem` that scale smoothly to high-DPI phone
 * screens (unlike fixed-resolution 64×64/88×88 raster icons, which gemstone replaces with vectors).
 */
enum class FirmwareChromeAsset(val storageName: String, val skinPath: String, val sha256: String) {
    /** Soft radial bloom at the active tip of the now-playing progress bar (`12×12`). */
    TimelineGlow(
        storageName = "timeline_glow.png",
        skinPath = "images\\timelineGlow.png",
        sha256 = "b50190e9bd3f8b5136860274431a3b8b6e8b8ffb17c5bdee5691f3343a719e83",
    ),

    /** Soft radial bloom used behind pressed round buttons and held album covers (`104×104`). */
    StarHalo(
        storageName = "star_halo.png",
        skinPath = "images\\star.png",
        sha256 = "28265d8252620374b988115df904f54f3578c7d3808d057e5bc4bf74800c35db",
    ),

    /** Soft feathered highlight behind held photo tiles (`76×76`). */
    PhotoHighlight(
        storageName = "photo_highlight.png",
        skinPath = "images\\highlight_photo.png",
        sha256 = "610ae9f03e95b5274ded473ec9aa2e3c9c1f0efa550461c503b293e389bcf8ce",
    ),
}

/**
 * Extracts and hashes the scale-well assets from a user-supplied Zune HD firmware package
 * (`PavoBaseline.cab` or an extracted `EXT.bin` / NB0 ROM image):
 * - All six UI TrueType faces (`ZegoeUI*.ttf`) from `EXT.bin` (required).
 * - Japanese and Korean TrueType fallback faces (`MeiryoForZune.ttf`, `MalgunForZune.ttf`) from
 *   `EXT.bin` (optional, chained behind each Zegoe UI weight on Android 10+).
 * - Soft feathered glow textures (`timelineGlow.png`, `star.png`, `highlight_photo.png`) from
 *   `NK.bin → skin_default.gem` when a CAB archive is supplied (optional).
 *
 * Expected hashes are for the final Zune HD firmware (4.5.114). The input file and every
 * extracted asset are SHA-256 hashed so the caller can report verification status clearly.
 */
object ZuneFirmwareFonts {
    /** Final Zune HD firmware version string. */
    const val EXPECTED_VERSION = "4.5.114"

    /** Expected SHA-256 hashes of the final Zune HD 4.5.114 firmware containers. */
    const val EXPECTED_CAB_NAME = "PavoBaseline.cab"
    const val EXPECTED_CAB_SHA256 = "f674a79af0db514aa934e4a630ee385f0445f9fab33bfe632da328fe55fd1702"
    const val EXPECTED_EXT_NAME = "EXT.bin"
    const val EXPECTED_EXT_SHA256 = "c2255daab91fbf013a0dd615da6ebb52865de511910e57a1700514b123821b63"
    const val EXPECTED_NK_NAME = "NK.bin"
    const val EXPECTED_NK_SHA256 = "43b4efcc5718e123d929873f3951e6500564c0733e422d8ec7bfad4d39dc2963"
    const val SKIN_PACKAGE_NAME = "skin_default.gem"

    /** Earlier Zune HD 4.5.109 `PavoBaseline.cab` SHA-256, also recognized if supplied. */
    const val KNOWN_45109_CAB_SHA256 = "d6f7f7587845a321f86d1c7df641fb020201c7788666b05d7f74af8c69420cb1"

    /** One expected UI font inside the Zune HD firmware's `EXT.bin` ROM image. */
    data class ExpectedFont(
        val slot: FaceSlot,
        val fileName: String,
        val sha256: String,
    )

    /** One expected CJK fallback font inside the Zune HD firmware's `EXT.bin` ROM image. */
    data class ExpectedFallbackFont(
        val key: String,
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

    /** CJK TrueType fallback faces in `EXT.bin`, with their 4.5.114 SHA-256 digests. */
    val ExpectedFallbackFonts: List<ExpectedFallbackFont> = listOf(
        ExpectedFallbackFont("ja", "MeiryoForZune.ttf", "31eaa6728655ba4889c0ff4abcc7b77bb6bb9006f6c37ac6721f857ec821c131"),
        ExpectedFallbackFont("ko", "MalgunForZune.ttf", "999b98ccb5ddf8f0f881de156a242e9363ce82eeac86465d499709b4c2cbf01c"),
    )

    /** One font extracted from a firmware file, with its measured SHA-256 digest. */
    class ExtractedFont(
        val slot: FaceSlot,
        val fileName: String,
        val bytes: ByteArray,
        val sha256: String,
        val hashMatches: Boolean,
    )

    /** One CJK fallback font extracted from `EXT.bin`, with its measured SHA-256 digest. */
    class ExtractedFallbackFont(
        val key: String,
        val fileName: String,
        val bytes: ByteArray,
        val sha256: String,
        val hashMatches: Boolean,
    )

    /** One soft glow/highlight PNG extracted from `NK.bin → skin_default.gem`. */
    class ExtractedChrome(
        val asset: FirmwareChromeAsset,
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

        /** All six UI fonts (plus any CJK fallback fonts and glow chrome) were extracted and validated. */
        data class Ready(
            val firmwareSha256: String,
            val matchedVersion: String?,
            val fonts: Map<FaceSlot, ExtractedFont>,
            val fallbackFonts: List<ExtractedFallbackFont> = emptyList(),
            val chrome: Map<FirmwareChromeAsset, ExtractedChrome> = emptyMap(),
        ) : Result() {
            val allFontHashesMatch: Boolean
                get() = fonts.values.all { it.hashMatches } &&
                    fallbackFonts.all { it.hashMatches } &&
                    chrome.values.all { it.hashMatches }
        }
    }

    /**
     * Reads a Zune HD firmware file from [source], using [workDir] for temporary extraction files
     * (all removed before returning).
     */
    fun extract(workDir: File, source: () -> InputStream?): Result {
        var inputFile: File? = null
        var extFile: File? = null
        var nkFile: File? = null
        try {
            workDir.mkdirs()
            val copied = File.createTempFile("zune-fw-in-", ".tmp", workDir)
            inputFile = copied
            val firmwareSha256 = copyAndHash(source, copied) ?: return Result.Unreadable
            val matchedVersion = knownVersionFor(firmwareSha256)

            val targetExt: File
            var extractedNk: File? = null
            when {
                CabReader.isCabinet(copied) -> {
                    val extTmp = File.createTempFile("zune-fw-ext-", ".bin", workDir)
                    extFile = extTmp
                    val nkTmp = File.createTempFile("zune-fw-nk-", ".bin", workDir)
                    nkFile = nkTmp
                    var matchedExt = false
                    var matchedNk = false
                    try {
                        extTmp.outputStream().buffered().use { extOut ->
                            nkTmp.outputStream().buffered().use { nkOut ->
                                CabReader.extractMatching(copied, maxBytesPerEntry = MAX_FIRMWARE_BYTES) { entry ->
                                    when {
                                        !matchedExt && entry.name.equals(EXPECTED_EXT_NAME, ignoreCase = true) -> {
                                            matchedExt = true
                                            extOut
                                        }
                                        !matchedNk && entry.name.equals(EXPECTED_NK_NAME, ignoreCase = true) -> {
                                            matchedNk = true
                                            nkOut
                                        }
                                        else -> null
                                    }
                                }
                            }
                        }
                    } catch (e: FirmwareFormatException) {
                        return Result.InvalidFirmware(firmwareSha256, e.message ?: "corrupt cab archive")
                    }
                    if (!matchedExt) {
                        return Result.InvalidFirmware(firmwareSha256, "no $EXPECTED_EXT_NAME inside cab archive")
                    }
                    targetExt = extTmp
                    if (matchedNk) extractedNk = nkTmp
                }
                WinCeRom.isRomImage(copied) -> targetExt = copied
                else -> return Result.InvalidFirmware(firmwareSha256, "not a cabinet or windows ce rom image")
            }

            val wantedFontNames = (
                ExpectedFonts.map { it.fileName.lowercase(Locale.ROOT) } +
                    ExpectedFallbackFonts.map { it.fileName.lowercase(Locale.ROOT) }
                ).toSet()
            val rawFontFiles = try {
                WinCeRom.extractFiles(targetExt, maxTotalBytes = MAX_EXTRACTED_FONTS_BYTES) {
                    it.lowercase(Locale.ROOT) in wantedFontNames
                }
            } catch (e: FirmwareFormatException) {
                return Result.InvalidFirmware(firmwareSha256, e.message ?: "corrupt rom image")
            }

            val byLowerName = rawFontFiles.entries.associate { (k, v) -> k.lowercase(Locale.ROOT) to v }
            val missing = ArrayList<String>()
            val extracted = LinkedHashMap<FaceSlot, ExtractedFont>()
            for (expected in ExpectedFonts) {
                val bytes = byLowerName[expected.fileName.lowercase(Locale.ROOT)]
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

            val fallbacks = ArrayList<ExtractedFallbackFont>()
            for (expected in ExpectedFallbackFonts) {
                val bytes = byLowerName[expected.fileName.lowercase(Locale.ROOT)] ?: continue
                if (FontFile.read(bytes) == null) continue
                val digest = sha256Hex(bytes)
                fallbacks += ExtractedFallbackFont(
                    key = expected.key,
                    fileName = expected.fileName,
                    bytes = bytes,
                    sha256 = digest,
                    hashMatches = digest == expected.sha256,
                )
            }

            val chrome = extractedNk?.let(::extractChromeFromNk).orEmpty()
            return Result.Ready(firmwareSha256, matchedVersion, extracted, fallbacks, chrome)
        } catch (_: IOException) {
            return Result.Unreadable
        } catch (_: SecurityException) {
            return Result.Unreadable
        } finally {
            inputFile?.delete()
            extFile?.delete()
            nkFile?.delete()
        }
    }

    /** Extracts the soft glow PNG textures from `NK.bin → skin_default.gem`, ignoring failures cleanly. */
    private fun extractChromeFromNk(nkFile: File): Map<FirmwareChromeAsset, ExtractedChrome> {
        val skinBytes = try {
            WinCeRom.extractFiles(nkFile, maxTotalBytes = MAX_SKIN_PACKAGE_BYTES) {
                it.equals(SKIN_PACKAGE_NAME, ignoreCase = true)
            }.values.firstOrNull()
        } catch (_: FirmwareFormatException) {
            null
        } ?: return emptyMap()

        val wantedPaths = FirmwareChromeAsset.entries.map { it.skinPath.lowercase(Locale.ROOT) }.toSet()
        val pngs = try {
            XuizReader.extractEntries(skinBytes, maxTotalBytes = MAX_CHROME_BYTES) {
                it.lowercase(Locale.ROOT) in wantedPaths
            }
        } catch (_: FirmwareFormatException) {
            return emptyMap()
        }
        val byLower = pngs.entries.associate { (k, v) -> k.lowercase(Locale.ROOT) to v }
        val result = LinkedHashMap<FirmwareChromeAsset, ExtractedChrome>()
        for (asset in FirmwareChromeAsset.entries) {
            val bytes = byLower[asset.skinPath.lowercase(Locale.ROOT)] ?: continue
            if (!XuizReader.isPng(bytes)) continue
            val digest = sha256Hex(bytes)
            result[asset] = ExtractedChrome(asset, bytes, digest, hashMatches = digest == asset.sha256)
        }
        return result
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

    /** Cap total extracted font bytes from `EXT.bin` (6 UI fonts + Japanese + Korean fallbacks ≈ 12.4 MiB). */
    private const val MAX_EXTRACTED_FONTS_BYTES = 16L * 1024 * 1024

    /** Cap `skin_default.gem` extraction from `NK.bin` (real file is 570 KiB). */
    private const val MAX_SKIN_PACKAGE_BYTES = 4L * 1024 * 1024

    /** Cap total extracted glow/highlight PNG bytes from `skin_default.gem` (real files total ~13 KiB). */
    private const val MAX_CHROME_BYTES = 512L * 1024
}
