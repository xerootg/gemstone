package io.github.xerootg.gemstone.firmware

import java.io.File
import java.io.RandomAccessFile
import java.util.Locale

/**
 * Reads uncompressed files out of a Windows CE XIP ROM image, either wrapped in the sparse
 * `B000FF\n` binary format (such as `EXT.bin` inside Zune HD firmware) or as a raw flat NB0 image.
 *
 * The image is never copied whole into memory: `B000FF\n` records are checksummed once and
 * indexed by virtual-offset span, then only the ROM table and requested files are read from disk.
 */
internal object WinCeRom {
    data class RomFile(
        val name: String,
        val realSize: Long,
        val compSize: Long,
        val loadOffset: Long,
    ) {
        val isUncompressed: Boolean get() = realSize > 0 && realSize == compSize
    }

    /** True when [file] starts with the `B000FF\n` header or has an `ECEC` signature at 0x40. */
    fun isRomImage(file: File): Boolean {
        val len = file.length()
        if (len < 15) return false
        return RandomAccessFile(file, "r").use { raf ->
            val head = ByteArray(7)
            raf.readFully(head)
            if (head.contentEquals(B000FF_MAGIC)) return@use true
            if (len < 0x4C) return@use false
            raf.seek(ECEC_OFFSET)
            val sig = ByteArray(4)
            raf.readFully(sig)
            sig.contentEquals(ECEC_MAGIC)
        }
    }

    /**
     * Opens [file], parses its XIP ROM `FILESentry` table, and extracts every distinct
     * uncompressed file (deduplicated case-insensitively) whose name matches [want], capped at
     * [maxTotalBytes] across all extracted files.
     */
    fun extractFiles(
        file: File,
        maxTotalBytes: Long = MAX_TOTAL_EXTRACTED,
        want: (String) -> Boolean,
    ): Map<String, ByteArray> {
        RandomAccessFile(file, "r").use { raf ->
            val image = openImage(raf)
            val entries = readFileTable(image)
            val result = LinkedHashMap<String, ByteArray>()
            val seenLower = HashSet<String>()
            var totalBytes = 0L
            for (entry in entries) {
                if (!want(entry.name)) continue
                if (!entry.isUncompressed) continue
                val key = entry.name.lowercase(Locale.ROOT)
                if (!seenLower.add(key)) continue
                if (entry.realSize > MAX_EXTRACTED_FILE || totalBytes + entry.realSize > maxTotalBytes) {
                    throw FirmwareFormatException("ROM file ${entry.name} exceeds extraction limit")
                }
                result[entry.name] = image.readBytes(entry.loadOffset, entry.realSize.toInt())
                totalBytes += entry.realSize
            }
            return result
        }
    }

    private fun openImage(raf: RandomAccessFile): ImageView {
        val fileLen = raf.length()
        if (fileLen < 15) throw FirmwareFormatException("ROM image is too short")
        val magic = ByteArray(7)
        raf.seek(0)
        raf.readFully(magic)
        return if (magic.contentEquals(B000FF_MAGIC)) {
            indexB000FF(raf, fileLen)
        } else {
            FlatImage(raf, fileLen)
        }
    }

    private fun indexB000FF(raf: RandomAccessFile, fileLen: Long): SparseImage {
        val hdr = ByteArray(8)
        raf.readFully(hdr)
        val imgStart = uint32LE(hdr, 0)
        val imgLen = uint32LE(hdr, 4)
        if (imgLen == 0L || imgLen > MAX_ROM_IMAGE) {
            throw FirmwareFormatException("Invalid B000FF image length: $imgLen")
        }

        val spans = ArrayList<Span>()
        val recHdr = ByteArray(12)
        val buf = ByteArray(64 * 1024)
        var pos = 15L
        var sawEnd = false

        while (pos + 12 <= fileLen) {
            raf.seek(pos)
            raf.readFully(recHdr)
            pos += 12
            val addr = uint32LE(recHdr, 0)
            val length = uint32LE(recHdr, 4)
            val expectedChecksum = uint32LE(recHdr, 8)
            if (addr == 0L && expectedChecksum == 0L) {
                sawEnd = true
                break
            }
            if (length == 0L) {
                throw FirmwareFormatException("Empty B000FF record at 0x${addr.toString(16)}")
            }
            if (spans.size >= MAX_B000FF_RECORDS) {
                throw FirmwareFormatException("Too many B000FF records (limit $MAX_B000FF_RECORDS)")
            }
            if (length > fileLen - pos) {
                throw FirmwareFormatException("Truncated B000FF record at $pos")
            }
            val relStart = addr - imgStart
            if (relStart < 0 || relStart + length > imgLen) {
                throw FirmwareFormatException("B000FF record outside image bounds")
            }
            // Verify unsigned 32-bit byte-sum checksum.
            var sum = 0L
            var left = length
            while (left > 0) {
                val n = raf.read(buf, 0, minOf(left, buf.size.toLong()).toInt())
                if (n <= 0) throw FirmwareFormatException("Unexpected EOF in B000FF record")
                for (i in 0 until n) sum += buf[i].toInt() and 0xFF
                left -= n
            }
            if ((sum and 0xFFFFFFFFL) != expectedChecksum) {
                throw FirmwareFormatException("B000FF record checksum mismatch at 0x${addr.toString(16)}")
            }
            spans += Span(relStart, length, pos)
            pos += length
        }
        if (!sawEnd) {
            throw FirmwareFormatException("Missing B000FF terminator record")
        }
        spans.sortBy { it.offset }
        for (i in 1 until spans.size) {
            if (spans[i].offset < spans[i - 1].offset + spans[i - 1].length) {
                throw FirmwareFormatException("Overlapping B000FF records at offset 0x${spans[i].offset.toString(16)}")
            }
        }
        return SparseImage(raf, imgLen, spans)
    }

    private fun readFileTable(image: ImageView): List<RomFile> {
        if (image.length < ECEC_OFFSET + 12) {
            throw FirmwareFormatException("ROM image too small for ECEC header")
        }
        val ecec = image.readBytes(ECEC_OFFSET, 12)
        if (!ecec.copyOfRange(0, 4).contentEquals(ECEC_MAGIC)) {
            throw FirmwareFormatException("Missing Windows CE ECEC signature")
        }
        val romHdrVa = uint32LE(ecec, 4)
        val romHdrPhys = uint32LE(ecec, 8)
        val vaBase = romHdrVa - romHdrPhys
        if (romHdrPhys + ROMHDR_SIZE > image.length) {
            throw FirmwareFormatException("ROMHDR offset out of bounds")
        }

        val romHdr = image.readBytes(romHdrPhys, ROMHDR_SIZE)
        val numMods = uint32LE(romHdr, 16)
        val numFiles = uint32LE(romHdr, 48)
        if (numMods > MAX_ROM_ENTRIES || numFiles > MAX_ROM_ENTRIES) {
            throw FirmwareFormatException("ROMHDR entry count out of bounds")
        }

        val filesOffset = romHdrPhys + ROMHDR_SIZE + numMods * TOC_ENTRY_SIZE
        val filesBytes = numFiles * FILE_ENTRY_SIZE
        if (filesOffset + filesBytes > image.length) {
            throw FirmwareFormatException("ROM file table out of bounds")
        }

        val table = image.readBytes(filesOffset, filesBytes.toInt())
        val entries = ArrayList<RomFile>(numFiles.toInt())
        for (i in 0 until numFiles.toInt()) {
            val base = i * FILE_ENTRY_SIZE
            val realSize = uint32LE(table, base + 12)
            val compSize = uint32LE(table, base + 16)
            val nameVa = uint32LE(table, base + 20)
            val loadVa = uint32LE(table, base + 24)
            val nameOffset = nameVa - vaBase
            val loadOffset = loadVa - vaBase
            if (nameOffset < 0 || nameOffset >= image.length) continue
            if (loadOffset < 0 || loadOffset + compSize > image.length) continue
            val name = readCString(image, nameOffset)
            if (name.isNotEmpty()) {
                entries += RomFile(name, realSize, compSize, loadOffset)
            }
        }
        return entries
    }

    private fun readCString(image: ImageView, offset: Long): String {
        val maxLen = minOf(256L, image.length - offset).toInt()
        if (maxLen <= 0) return ""
        val bytes = image.readBytes(offset, maxLen)
        val zero = bytes.indexOf(0)
        val len = if (zero >= 0) zero else bytes.size
        return String(bytes, 0, len, Charsets.ISO_8859_1)
    }

    private interface ImageView {
        val length: Long
        fun readBytes(offset: Long, count: Int): ByteArray
    }

    private class FlatImage(private val raf: RandomAccessFile, override val length: Long) : ImageView {
        override fun readBytes(offset: Long, count: Int): ByteArray {
            if (offset < 0 || count < 0 || offset + count > length) {
                throw FirmwareFormatException("ROM read out of bounds ($offset + $count > $length)")
            }
            val out = ByteArray(count)
            raf.seek(offset)
            raf.readFully(out)
            return out
        }
    }

    private data class Span(val offset: Long, val length: Long, val fileOffset: Long)

    private class SparseImage(
        private val raf: RandomAccessFile,
        override val length: Long,
        private val spans: List<Span>,
    ) : ImageView {
        override fun readBytes(offset: Long, count: Int): ByteArray {
            if (offset < 0 || count < 0 || offset + count > length) {
                throw FirmwareFormatException("Sparse ROM read out of bounds ($offset + $count > $length)")
            }
            val out = ByteArray(count)
            if (count == 0) return out
            val reqEnd = offset + count
            // Binary search to the first span that could overlap [offset, reqEnd).
            var lo = 0
            var hi = spans.size
            while (lo < hi) {
                val mid = (lo + hi) ushr 1
                if (spans[mid].offset + spans[mid].length <= offset) lo = mid + 1 else hi = mid
            }
            var idx = lo
            while (idx < spans.size && spans[idx].offset < reqEnd) {
                val span = spans[idx]
                val overlapStart = maxOf(offset, span.offset)
                val overlapEnd = minOf(reqEnd, span.offset + span.length)
                if (overlapEnd > overlapStart) {
                    val copyLen = (overlapEnd - overlapStart).toInt()
                    raf.seek(span.fileOffset + (overlapStart - span.offset))
                    raf.readFully(out, (overlapStart - offset).toInt(), copyLen)
                }
                idx++
            }
            return out
        }
    }

    private fun uint32LE(b: ByteArray, off: Int): Long =
        ((b[off].toInt() and 0xFF).toLong()) or
            (((b[off + 1].toInt() and 0xFF).toLong()) shl 8) or
            (((b[off + 2].toInt() and 0xFF).toLong()) shl 16) or
            (((b[off + 3].toInt() and 0xFF).toLong()) shl 24)

    private val B000FF_MAGIC = "B000FF\n".toByteArray(Charsets.US_ASCII)
    private val ECEC_MAGIC = "ECEC".toByteArray(Charsets.US_ASCII)

    private const val ECEC_OFFSET = 0x40L
    private const val ROMHDR_SIZE = 84
    private const val TOC_ENTRY_SIZE = 32L
    private const val FILE_ENTRY_SIZE = 28
    private const val MAX_ROM_IMAGE = 128L * 1024 * 1024
    private const val MAX_ROM_ENTRIES = 8192L
    private const val MAX_B000FF_RECORDS = 16384
    private const val MAX_EXTRACTED_FILE = 16L * 1024 * 1024
    private const val MAX_TOTAL_EXTRACTED = 16L * 1024 * 1024
}
