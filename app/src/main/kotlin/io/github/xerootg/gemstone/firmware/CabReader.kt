package io.github.xerootg.gemstone.firmware

import java.io.File
import java.io.OutputStream
import java.io.RandomAccessFile
import java.util.zip.DataFormatException
import java.util.zip.Inflater

/**
 * Reads Microsoft Cabinet (`.cab`, `MSCF`) archives and streams individual entries out.
 *
 * Supports uncompressed (`NONE`), `MSZIP`, and `LZX` (window 15..21) folders, validates CFDATA
 * checksums when present, and stops decompressing as soon as the requested entry finishes.
 */
internal object CabReader {
    data class Entry(
        val name: String,
        val size: Long,
        val folderOffset: Long,
        val folderIndex: Int,
    )

    private data class Folder(
        val dataOffset: Long,
        val dataBlocks: Int,
        val compressType: Int,
    )

    private data class Archive(
        val folders: List<Folder>,
        val entries: List<Entry>,
        val dataReserve: Int,
    )

    /** True when [file] starts with the `MSCF` Cabinet signature. */
    fun isCabinet(file: File): Boolean {
        if (file.length() < 36) return false
        return RandomAccessFile(file, "r").use { raf ->
            val magic = ByteArray(4)
            raf.readFully(magic)
            magic[0] == 'M'.code.toByte() &&
                magic[1] == 'S'.code.toByte() &&
                magic[2] == 'C'.code.toByte() &&
                magic[3] == 'F'.code.toByte()
        }
    }

    /** Lists the entries inside [file], throwing [FirmwareFormatException] if malformed. */
    fun listEntries(file: File): List<Entry> = RandomAccessFile(file, "r").use { readArchive(it).entries }

    /**
     * Extracts the first entry matching [predicate] into [out] and returns its [Entry], or null
     * if no entry matches.
     */
    fun extractFirst(file: File, predicate: (Entry) -> Boolean, out: OutputStream): Entry? {
        RandomAccessFile(file, "r").use { raf ->
            val archive = readArchive(raf)
            val target = archive.entries.firstOrNull(predicate) ?: return null
            if (target.folderIndex !in archive.folders.indices) {
                throw FirmwareFormatException("CAB entry ${target.name} references missing folder ${target.folderIndex}")
            }
            extractEntry(raf, archive.folders[target.folderIndex], archive.dataReserve, target, out)
            return target
        }
    }

    private fun readArchive(raf: RandomAccessFile): Archive {
        val fileLen = raf.length()
        if (fileLen < 36) throw FirmwareFormatException("File too short to be a CAB archive")
        val header = ByteArray(36)
        raf.seek(0)
        raf.readFully(header)
        if (header[0] != 'M'.code.toByte() || header[1] != 'S'.code.toByte() ||
            header[2] != 'C'.code.toByte() || header[3] != 'F'.code.toByte()
        ) {
            throw FirmwareFormatException("Missing MSCF signature")
        }
        val cbCabinet = uint32LE(header, 8)
        val coffFiles = uint32LE(header, 16)
        val cFolders = uint16LE(header, 26)
        val cFiles = uint16LE(header, 28)
        val flags = uint16LE(header, 30)

        if (cbCabinet > fileLen || cbCabinet < 36) {
            throw FirmwareFormatException("CAB header size out of bounds")
        }
        if ((flags and (FLAG_PREV_CABINET or FLAG_NEXT_CABINET)) != 0) {
            throw FirmwareFormatException("Multi-volume CAB archives are not supported")
        }
        if (cFolders <= 0 || cFiles <= 0) {
            throw FirmwareFormatException("CAB archive has no files")
        }

        var pos = 36L
        var headerReserve = 0
        var folderReserve = 0
        var dataReserve = 0
        if ((flags and FLAG_RESERVE_PRESENT) != 0) {
            if (pos + 4 > cbCabinet) throw FirmwareFormatException("Truncated CAB reserve header")
            val reserve = ByteArray(4)
            raf.seek(pos)
            raf.readFully(reserve)
            headerReserve = uint16LE(reserve, 0)
            folderReserve = reserve[2].toInt() and 0xFF
            dataReserve = reserve[3].toInt() and 0xFF
            pos += 4L + headerReserve
        }

        val folders = ArrayList<Folder>(cFolders)
        val folderBuf = ByteArray(8)
        for (i in 0 until cFolders) {
            if (pos + 8 + folderReserve > cbCabinet) throw FirmwareFormatException("Truncated CAB folder table")
            raf.seek(pos)
            raf.readFully(folderBuf)
            val dataOffset = uint32LE(folderBuf, 0)
            val dataBlocks = uint16LE(folderBuf, 4)
            val compressType = uint16LE(folderBuf, 6)
            if (dataOffset >= cbCabinet) throw FirmwareFormatException("CAB folder data offset out of bounds")
            folders += Folder(dataOffset, dataBlocks, compressType)
            pos += 8L + folderReserve
        }

        if (coffFiles >= cbCabinet) throw FirmwareFormatException("CAB file table offset out of bounds")
        raf.seek(coffFiles)
        val entries = ArrayList<Entry>(cFiles)
        val fileBuf = ByteArray(16)
        for (i in 0 until cFiles) {
            if (raf.filePointer + 16 > cbCabinet) throw FirmwareFormatException("Truncated CAB file entry")
            raf.readFully(fileBuf)
            val size = uint32LE(fileBuf, 0)
            val folderOffset = uint32LE(fileBuf, 4)
            val folderIndex = uint16LE(fileBuf, 8)
            val name = readCString(raf, cbCabinet)
            entries += Entry(name, size, folderOffset, folderIndex)
        }
        return Archive(folders, entries, dataReserve)
    }

    private fun extractEntry(
        raf: RandomAccessFile,
        folder: Folder,
        dataReserve: Int,
        entry: Entry,
        out: OutputStream,
    ) {
        val method = folder.compressType and 0x000F
        val lzx = when (method) {
            COMPRESS_NONE, COMPRESS_MSZIP -> null
            COMPRESS_LZX -> LzxDecoder((folder.compressType ushr 8) and 0x1F)
            else -> throw FirmwareFormatException("Unsupported CAB compression method: 0x${folder.compressType.toString(16)}")
        }

        val fileLen = raf.length()
        raf.seek(folder.dataOffset)

        val blockHeader = ByteArray(8)
        var compBuf = ByteArray(MAX_COMP_BLOCK)
        val uncompBuf = ByteArray(MAX_UNCOMP_BLOCK)
        var folderPos = 0L
        val targetStart = entry.folderOffset
        val targetEnd = entry.folderOffset + entry.size
        var written = 0L

        // For MSZIP, retain the previous uncompressed block as preset dictionary when needed.
        var prevUncomp: ByteArray? = null
        var prevUncompLen = 0

        for (block in 0 until folder.dataBlocks) {
            if (folderPos >= targetEnd) break
            if (raf.filePointer + 8 + dataReserve > fileLen) {
                throw FirmwareFormatException("Truncated CAB CFDATA header at block $block")
            }
            raf.readFully(blockHeader)
            val csum = int32LE(blockHeader, 0)
            val cbData = uint16LE(blockHeader, 4)
            val cbUncomp = uint16LE(blockHeader, 6)
            if (cbUncomp == 0 || cbUncomp > MAX_UNCOMP_BLOCK) {
                throw FirmwareFormatException("Invalid CAB block uncompressed size: $cbUncomp")
            }
            if (dataReserve > 0) {
                raf.skipBytes(dataReserve)
            }
            if (raf.filePointer + cbData > fileLen) {
                throw FirmwareFormatException("Truncated CAB CFDATA payload at block $block")
            }
            if (cbData > compBuf.size) compBuf = ByteArray(cbData)
            raf.readFully(compBuf, 0, cbData)

            if (csum != 0) {
                val actual = computeChecksum(blockHeader, compBuf, cbData)
                if (actual != csum) {
                    throw FirmwareFormatException("CAB block $block checksum mismatch")
                }
            }

            when (method) {
                COMPRESS_NONE -> {
                    if (cbData != cbUncomp) throw FirmwareFormatException("CAB uncompressed block size mismatch")
                    System.arraycopy(compBuf, 0, uncompBuf, 0, cbUncomp)
                }
                COMPRESS_MSZIP -> {
                    decodeMsZip(compBuf, cbData, uncompBuf, cbUncomp, prevUncomp, prevUncompLen)
                    if (prevUncomp == null) prevUncomp = ByteArray(MAX_UNCOMP_BLOCK)
                    System.arraycopy(uncompBuf, 0, prevUncomp, 0, cbUncomp)
                    prevUncompLen = cbUncomp
                }
                COMPRESS_LZX -> {
                    lzx!!.decodeFrame(compBuf, cbData, uncompBuf, cbUncomp)
                }
            }

            val blockStart = folderPos
            val blockEnd = folderPos + cbUncomp
            if (blockEnd > targetStart && blockStart < targetEnd) {
                val sliceStart = (maxOf(blockStart, targetStart) - blockStart).toInt()
                val sliceEnd = (minOf(blockEnd, targetEnd) - blockStart).toInt()
                val count = sliceEnd - sliceStart
                out.write(uncompBuf, sliceStart, count)
                written += count
            }
            folderPos = blockEnd
        }

        if (written != entry.size) {
            throw FirmwareFormatException("Truncated CAB entry ${entry.name}: got $written of ${entry.size} bytes")
        }
    }

    private fun decodeMsZip(
        comp: ByteArray,
        compLen: Int,
        out: ByteArray,
        uncompLen: Int,
        dict: ByteArray?,
        dictLen: Int,
    ) {
        if (compLen < 2 || comp[0] != 'C'.code.toByte() || comp[1] != 'K'.code.toByte()) {
            throw FirmwareFormatException("Invalid MSZIP block signature")
        }
        val inflater = Inflater(true)
        try {
            if (dict != null && dictLen > 0) {
                inflater.setDictionary(dict, 0, dictLen)
            }
            inflater.setInput(comp, 2, compLen - 2)
            var total = 0
            while (total < uncompLen && !inflater.finished()) {
                val n = inflater.inflate(out, total, uncompLen - total)
                if (n == 0) {
                    if (inflater.needsInput() || inflater.needsDictionary()) {
                        throw FirmwareFormatException("Truncated MSZIP block")
                    }
                    break
                }
                total += n
            }
            if (total != uncompLen) {
                throw FirmwareFormatException("MSZIP block size mismatch: got $total expected $uncompLen")
            }
        } catch (e: DataFormatException) {
            throw FirmwareFormatException("Corrupt MSZIP block: ${e.message}")
        } finally {
            inflater.end()
        }
    }

    /** Microsoft Cabinet CFDATA XOR checksum (includes cbData + cbUncomp + payload). */
    internal fun computeChecksum(blockHeader: ByteArray, data: ByteArray, len: Int): Int {
        var csum = csumPartial(data, 0, len, 0)
        csum = csumPartial(blockHeader, 4, 4, csum)
        return csum
    }

    private fun csumPartial(buf: ByteArray, offset: Int, len: Int, seed: Int): Int {
        var csum = seed
        var i = offset
        val end = offset + len
        while (i + 4 <= end) {
            val word = (buf[i].toInt() and 0xFF) or
                ((buf[i + 1].toInt() and 0xFF) shl 8) or
                ((buf[i + 2].toInt() and 0xFF) shl 16) or
                ((buf[i + 3].toInt() and 0xFF) shl 24)
            csum = csum xor word
            i += 4
        }
        var tail = 0
        when (end - i) {
            3 -> {
                tail = ((buf[i].toInt() and 0xFF) shl 16) or
                    ((buf[i + 1].toInt() and 0xFF) shl 8) or
                    (buf[i + 2].toInt() and 0xFF)
            }
            2 -> {
                tail = ((buf[i].toInt() and 0xFF) shl 8) or
                    (buf[i + 1].toInt() and 0xFF)
            }
            1 -> {
                tail = buf[i].toInt() and 0xFF
            }
        }
        return csum xor tail
    }

    private fun readCString(raf: RandomAccessFile, limit: Long): String {
        val bytes = ByteArray(256)
        var len = 0
        while (raf.filePointer < limit && len < bytes.size) {
            val b = raf.read()
            if (b <= 0) return String(bytes, 0, len, Charsets.ISO_8859_1)
            bytes[len++] = b.toByte()
        }
        throw FirmwareFormatException("Unterminated filename in CAB header")
    }

    private fun uint16LE(b: ByteArray, off: Int): Int =
        (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8)

    private fun int32LE(b: ByteArray, off: Int): Int =
        (b[off].toInt() and 0xFF) or
            ((b[off + 1].toInt() and 0xFF) shl 8) or
            ((b[off + 2].toInt() and 0xFF) shl 16) or
            ((b[off + 3].toInt() and 0xFF) shl 24)

    private fun uint32LE(b: ByteArray, off: Int): Long = int32LE(b, off).toLong() and 0xFFFFFFFFL

    private const val FLAG_PREV_CABINET = 0x0001
    private const val FLAG_NEXT_CABINET = 0x0002
    private const val FLAG_RESERVE_PRESENT = 0x0004

    private const val COMPRESS_NONE = 0
    private const val COMPRESS_MSZIP = 1
    private const val COMPRESS_LZX = 3

    private const val MAX_UNCOMP_BLOCK = 32768
    private const val MAX_COMP_BLOCK = 32768 + 6144
}
