package io.github.xerootg.gemstone.firmware

import java.io.File
import java.io.OutputStream
import java.io.RandomAccessFile
import java.util.IdentityHashMap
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
        val cabinetSize: Long,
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
     * if no entry matches. Refuses entries larger than [maxBytes] or folders whose uncompressed
     * prefix exceeds [maxFolderBytes].
     */
    fun extractFirst(
        file: File,
        predicate: (Entry) -> Boolean,
        out: OutputStream,
        maxBytes: Long = MAX_EXTRACT_BYTES,
        maxFolderBytes: Long = MAX_FOLDER_BYTES,
    ): Entry? {
        var matched: Entry? = null
        extractMatching(
            file = file,
            maxBytesPerEntry = maxBytes,
            maxFolderBytes = maxFolderBytes,
            select = { entry ->
                if (matched == null && predicate(entry)) {
                    matched = entry
                    out
                } else {
                    null
                }
            },
        )
        return matched
    }

    /**
     * Extracts every entry for which [select] returns a non-null [OutputStream] in a single pass
     * per Cabinet folder, stopping each folder as soon as its last selected entry finishes.
     */
    fun extractMatching(
        file: File,
        maxBytesPerEntry: Long = MAX_EXTRACT_BYTES,
        maxFolderBytes: Long = MAX_FOLDER_BYTES,
        select: (Entry) -> OutputStream?,
    ): List<Entry> {
        RandomAccessFile(file, "r").use { raf ->
            val archive = readArchive(raf)
            val targetsByFolder = LinkedHashMap<Int, ArrayList<Pair<Entry, OutputStream>>>()
            val selected = ArrayList<Entry>()
            val seenStreams = IdentityHashMap<OutputStream, Boolean>()
            var totalSelectedBytes = 0L
            for (entry in archive.entries) {
                val out = select(entry) ?: continue
                if (seenStreams.put(out, true) != null) {
                    throw FirmwareFormatException("Duplicate output stream bound for CAB entry ${entry.name}")
                }
                if (entry.size > maxBytesPerEntry) {
                    throw FirmwareFormatException("CAB entry ${entry.name} exceeds size limit (${entry.size} bytes)")
                }
                if (totalSelectedBytes + entry.size > maxFolderBytes) {
                    throw FirmwareFormatException("Total CAB extraction size exceeds limit")
                }
                if (entry.folderOffset + entry.size > maxFolderBytes) {
                    throw FirmwareFormatException("CAB folder stream exceeds size limit (${entry.folderOffset + entry.size} bytes)")
                }
                if (entry.folderIndex !in archive.folders.indices) {
                    throw FirmwareFormatException("CAB entry ${entry.name} references missing folder ${entry.folderIndex}")
                }
                targetsByFolder.getOrPut(entry.folderIndex) { ArrayList() } += entry to out
                selected += entry
                totalSelectedBytes += entry.size
            }
            for ((folderIndex, targets) in targetsByFolder) {
                extractFolderTargets(
                    raf = raf,
                    cabinetSize = archive.cabinetSize,
                    folder = archive.folders[folderIndex],
                    dataReserve = archive.dataReserve,
                    targets = targets,
                    maxFolderBytes = maxFolderBytes,
                )
            }
            return selected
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
        return Archive(cbCabinet, folders, entries, dataReserve)
    }

    private fun extractFolderTargets(
        raf: RandomAccessFile,
        cabinetSize: Long,
        folder: Folder,
        dataReserve: Int,
        targets: List<Pair<Entry, OutputStream>>,
        maxFolderBytes: Long,
    ) {
        val method = folder.compressType and 0x000F
        val lzx = when (method) {
            COMPRESS_NONE, COMPRESS_MSZIP -> null
            COMPRESS_LZX -> LzxDecoder((folder.compressType ushr 8) and 0x1F)
            else -> throw FirmwareFormatException("Unsupported CAB compression method: 0x${folder.compressType.toString(16)}")
        }

        raf.seek(folder.dataOffset)

        val blockHeader = ByteArray(8)
        val reserveBuf = if (dataReserve > 0) ByteArray(dataReserve) else null
        var compBuf = ByteArray(MAX_COMP_BLOCK)
        val uncompBuf = ByteArray(MAX_UNCOMP_BLOCK)
        var folderPos = 0L
        val lastTargetEnd = targets.maxOf { (entry, _) -> entry.folderOffset + entry.size }
        val written = LongArray(targets.size)

        // For MSZIP, retain the previous uncompressed block as preset dictionary when needed.
        var prevUncomp: ByteArray? = null
        var prevUncompLen = 0

        for (block in 0 until folder.dataBlocks) {
            if (folderPos >= lastTargetEnd) break
            if (raf.filePointer + 8 + dataReserve > cabinetSize) {
                throw FirmwareFormatException("Truncated CAB CFDATA header at block $block")
            }
            raf.readFully(blockHeader)
            val csum = int32LE(blockHeader, 0)
            val cbData = uint16LE(blockHeader, 4)
            val cbUncomp = uint16LE(blockHeader, 6)
            if (cbUncomp == 0 || cbUncomp > MAX_UNCOMP_BLOCK) {
                throw FirmwareFormatException("Invalid CAB block uncompressed size: $cbUncomp")
            }
            if (folderPos + cbUncomp > maxFolderBytes) {
                throw FirmwareFormatException("CAB folder exceeds uncompressed size limit")
            }
            if (reserveBuf != null) {
                raf.readFully(reserveBuf)
            }
            if (raf.filePointer + cbData > cabinetSize) {
                throw FirmwareFormatException("Truncated CAB CFDATA payload at block $block")
            }
            if (cbData > compBuf.size) compBuf = ByteArray(cbData)
            raf.readFully(compBuf, 0, cbData)

            if (csum != 0) {
                val actual = computeChecksum(blockHeader, compBuf, cbData, reserveBuf)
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
            for (i in targets.indices) {
                val (entry, out) = targets[i]
                val targetStart = entry.folderOffset
                val targetEnd = targetStart + entry.size
                if (blockEnd > targetStart && blockStart < targetEnd) {
                    val sliceStart = (maxOf(blockStart, targetStart) - blockStart).toInt()
                    val sliceEnd = (minOf(blockEnd, targetEnd) - blockStart).toInt()
                    val count = sliceEnd - sliceStart
                    out.write(uncompBuf, sliceStart, count)
                    written[i] += count
                }
            }
            folderPos = blockEnd
        }

        for (i in targets.indices) {
            val (entry, _) = targets[i]
            if (written[i] != entry.size) {
                throw FirmwareFormatException("Truncated CAB entry ${entry.name}: got ${written[i]} of ${entry.size} bytes")
            }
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

    /** Microsoft Cabinet CFDATA XOR checksum (includes cbData, cbUncomp, optional abReserve and payload). */
    internal fun computeChecksum(blockHeader: ByteArray, data: ByteArray, len: Int, reserve: ByteArray? = null): Int {
        var csum = csumPartial(data, 0, len, 0)
        if (reserve != null && reserve.isNotEmpty()) {
            csum = csumPartial(reserve, 0, reserve.size, csum)
        }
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
    private const val MAX_EXTRACT_BYTES = 64L * 1024 * 1024
    private const val MAX_FOLDER_BYTES = 128L * 1024 * 1024
}
