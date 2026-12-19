package io.github.xerootg.gemstone.firmware

import java.util.Locale

/**
 * Reads entries out of a Microsoft XUIZ archive (`.gem` skin/scene packages inside Zune HD
 * firmware's `NK.bin`), validating every header and entry bound before copying bytes.
 */
internal object XuizReader {
    /**
     * Extracts every distinct entry (deduplicated case-insensitively) from a XUIZ [archive] whose
     * name matches [want], capped at [maxTotalBytes] across all extracted entries.
     */
    fun extractEntries(
        archive: ByteArray,
        maxTotalBytes: Long = MAX_TOTAL_EXTRACTED,
        want: (String) -> Boolean,
    ): Map<String, ByteArray> {
        if (archive.size < HEADER_SIZE) {
            throw FirmwareFormatException("XUIZ archive is too short")
        }
        if (archive[0] != 'X'.code.toByte() || archive[1] != 'U'.code.toByte() ||
            archive[2] != 'I'.code.toByte() || archive[3] != 'Z'.code.toByte()
        ) {
            throw FirmwareFormatException("Missing XUIZ signature")
        }
        val version = uint32BE(archive, 4)
        if (version != 1L) {
            throw FirmwareFormatException("Unsupported XUIZ version: $version")
        }
        val declaredSize = uint32BE(archive, 8)
        if (declaredSize < HEADER_SIZE || declaredSize > archive.size.toLong()) {
            throw FirmwareFormatException("XUIZ size out of bounds ($declaredSize vs ${archive.size})")
        }
        val tableSize = uint32BE(archive, 16)
        val entryCount = uint16BE(archive, 20)
        if (entryCount > MAX_ENTRIES) {
            throw FirmwareFormatException("XUIZ entry count out of bounds: $entryCount")
        }
        val dataBase = HEADER_SIZE.toLong() + tableSize
        if (dataBase > declaredSize) {
            throw FirmwareFormatException("XUIZ entry table extends past archive end")
        }

        val result = LinkedHashMap<String, ByteArray>()
        val seenLower = HashSet<String>()
        var totalBytes = 0L
        var pos = HEADER_SIZE
        val tableEnd = dataBase.toInt()

        for (i in 0 until entryCount) {
            if (pos + 9 > tableEnd) {
                throw FirmwareFormatException("Truncated XUIZ entry header at index $i")
            }
            val size = uint32BE(archive, pos)
            val offset = uint32BE(archive, pos + 4)
            val nameLen = archive[pos + 8].toInt() and 0xFF
            pos += 9
            val nameBytes = nameLen * 2
            if (pos + nameBytes > tableEnd) {
                throw FirmwareFormatException("Truncated XUIZ entry name at index $i")
            }
            val name = String(archive, pos, nameBytes, Charsets.UTF_16BE)
            pos += nameBytes

            val start = dataBase + offset
            if (start < dataBase || start + size > declaredSize) {
                throw FirmwareFormatException("XUIZ entry $name points outside archive bounds")
            }
            if (!want(name)) continue
            val key = name.lowercase(Locale.ROOT)
            if (!seenLower.add(key)) continue
            if (size > maxTotalBytes || totalBytes + size > maxTotalBytes) {
                throw FirmwareFormatException("XUIZ extraction exceeds size limit")
            }
            result[name] = archive.copyOfRange(start.toInt(), (start + size).toInt())
            totalBytes += size
        }
        return result
    }

    /** True when [bytes] starts with a valid PNG IHDR whose dimensions are within `1..maxDimension`. */
    fun isPng(bytes: ByteArray, maxDimension: Int = MAX_PNG_DIMENSION): Boolean {
        if (bytes.size < 24 || !PNG_MAGIC.indices.all { bytes[it] == PNG_MAGIC[it] }) return false
        // First chunk must be IHDR (length 13, type "IHDR", 4-byte width, 4-byte height).
        if (uint32BE(bytes, 8) != 13L) return false
        if (bytes[12] != 'I'.code.toByte() || bytes[13] != 'H'.code.toByte() ||
            bytes[14] != 'D'.code.toByte() || bytes[15] != 'R'.code.toByte()
        ) return false
        val width = uint32BE(bytes, 16)
        val height = uint32BE(bytes, 20)
        return width in 1L..maxDimension.toLong() && height in 1L..maxDimension.toLong()
    }

    private fun uint16BE(b: ByteArray, off: Int): Int =
        ((b[off].toInt() and 0xFF) shl 8) or (b[off + 1].toInt() and 0xFF)

    private fun uint32BE(b: ByteArray, off: Int): Long =
        (((b[off].toInt() and 0xFF).toLong()) shl 24) or
            (((b[off + 1].toInt() and 0xFF).toLong()) shl 16) or
            (((b[off + 2].toInt() and 0xFF).toLong()) shl 8) or
            ((b[off + 3].toInt() and 0xFF).toLong())

    private const val HEADER_SIZE = 22
    private const val MAX_ENTRIES = 1024
    private const val MAX_TOTAL_EXTRACTED = 4L * 1024 * 1024
    private const val MAX_PNG_DIMENSION = 512

    private val PNG_MAGIC = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
    )
}
