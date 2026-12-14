package io.github.xerootg.gemstone.firmware

import java.io.IOException

/** Thrown when a firmware container or ROM image is malformed or unsupported. */
class FirmwareFormatException(message: String) : IOException(message)

/**
 * Decompresses Microsoft Cabinet LZX streams (window sizes 15..21, corresponding to 32 KiB..2 MiB).
 *
 * Each Cabinet CFDATA block is decoded via [decodeFrame] in sequence, preserving the sliding
 * window, Huffman code-length deltas, repeated match offsets and active block state across frames.
 */
internal class LzxDecoder(windowBits: Int) {
    private val windowSize: Int
    private val windowMask: Int
    private val window: ByteArray
    private var windowPos = 0

    private val numPositionSlots: Int
    private val mainTreeElements: Int
    private val mainLengths: IntArray
    private val lengthLengths = IntArray(NUM_SECONDARY_LENGTHS)
    private var mainTable: HuffmanTable? = null
    private var lengthTable: HuffmanTable? = null
    private var alignedTable: HuffmanTable? = null

    private var r0 = 1
    private var r1 = 1
    private var r2 = 1

    private var headerRead = false
    private var intelE8 = false
    private var intelFileSize = 0
    private var frameNumber = 0
    private var framePos = 0

    private var blockType = BLOCK_INVALID
    private var blockRemaining = 0

    // Per-frame compressed input buffer and MSB-first 16-bit LE bit reader.
    private var input = ByteArray(0)
    private var inPos = 0
    private var inEnd = 0
    private var bitBuf = 0
    private var bitsLeft = 0

    init {
        if (windowBits !in 15..21) {
            throw FirmwareFormatException("Unsupported LZX window size: $windowBits")
        }
        windowSize = 1 shl windowBits
        windowMask = windowSize - 1
        window = ByteArray(windowSize)
        numPositionSlots = when (windowBits) {
            20 -> 42
            21 -> 50
            else -> windowBits * 2
        }
        mainTreeElements = NUM_CHARS + numPositionSlots * 8
        mainLengths = IntArray(mainTreeElements)
    }

    /**
     * Decodes one Cabinet CFDATA block ([compressed], length [compressedLength]) into [output]
     * (exact length [uncompressedLength], at most 32768).
     */
    fun decodeFrame(
        compressed: ByteArray,
        compressedLength: Int,
        output: ByteArray,
        uncompressedLength: Int,
    ) {
        if (uncompressedLength < 0 || uncompressedLength > MAX_FRAME_SIZE || uncompressedLength > output.size) {
            throw FirmwareFormatException("Invalid LZX frame size: $uncompressedLength")
        }
        if (compressedLength < 0 || compressedLength > compressed.size) {
            throw FirmwareFormatException("Invalid LZX compressed size: $compressedLength")
        }

        input = compressed
        inPos = 0
        inEnd = compressedLength
        bitBuf = 0
        bitsLeft = 0

        if (!headerRead) {
            headerRead = true
            intelE8 = readBits(1) != 0
            if (intelE8) {
                val hi = readBits(16)
                val lo = readBits(16)
                intelFileSize = (hi shl 16) or lo
            }
        }

        val startWindowPos = windowPos
        var remaining = uncompressedLength

        while (remaining > 0) {
            if (blockRemaining == 0) {
                readBlockHeader()
            }

            val run = minOf(remaining, blockRemaining)
            when (blockType) {
                BLOCK_VERBATIM -> decodeCompressed(run, aligned = false)
                BLOCK_ALIGNED -> decodeCompressed(run, aligned = true)
                BLOCK_UNCOMPRESSED -> decodeUncompressed(run)
                else -> throw FirmwareFormatException("Invalid LZX block type: $blockType")
            }
            remaining -= run
            blockRemaining -= run
            if (blockRemaining == 0 && blockType == BLOCK_UNCOMPRESSED && (uncompressedBlockSize and 1) != 0) {
                // Odd-length uncompressed blocks end with a single pad byte.
                if (inPos < inEnd) inPos++
            }
        }

        // Copy decoded bytes out of the sliding window into [output].
        val firstPart = minOf(uncompressedLength, windowSize - startWindowPos)
        System.arraycopy(window, startWindowPos, output, 0, firstPart)
        if (firstPart < uncompressedLength) {
            System.arraycopy(window, 0, output, firstPart, uncompressedLength - firstPart)
        }

        // Apply Intel E8 call translation reversal when enabled for the first 32768 frames.
        if (intelE8 && intelFileSize != 0 && frameNumber < 32768 && uncompressedLength > 10) {
            reverseIntelE8(output, uncompressedLength, framePos, intelFileSize)
        }

        frameNumber++
        framePos += uncompressedLength
    }

    private var uncompressedBlockSize = 0

    private fun readBlockHeader() {
        blockType = readBits(3)
        blockRemaining = (readBits(8) shl 16) or readBits(16)
        if (blockRemaining <= 0) {
            throw FirmwareFormatException("Empty LZX block")
        }
        when (blockType) {
            BLOCK_ALIGNED -> {
                val alignedLengths = IntArray(ALIGNED_NUM_ELEMENTS) { readBits(3) }
                alignedTable = HuffmanTable.build(alignedLengths, ALIGNED_TABLE_BITS)
                readMainAndLengthTrees()
            }
            BLOCK_VERBATIM -> {
                alignedTable = null
                readMainAndLengthTrees()
            }
            BLOCK_UNCOMPRESSED -> {
                uncompressedBlockSize = blockRemaining
                alignForUncompressed()
                r0 = readIntLE()
                r1 = readIntLE()
                r2 = readIntLE()
                if (r0 <= 0 || r1 <= 0 || r2 <= 0) {
                    throw FirmwareFormatException("Invalid LZX uncompressed block offsets")
                }
            }
            else -> throw FirmwareFormatException("Unsupported LZX block type: $blockType")
        }
    }

    private fun readMainAndLengthTrees() {
        readLengths(mainLengths, 0, NUM_CHARS)
        readLengths(mainLengths, NUM_CHARS, mainTreeElements)
        mainTable = HuffmanTable.build(mainLengths, MAIN_TABLE_BITS)
        readLengths(lengthLengths, 0, NUM_SECONDARY_LENGTHS)
        lengthTable = HuffmanTable.build(lengthLengths, LENGTH_TABLE_BITS)
    }

    private fun readLengths(lengths: IntArray, start: Int, end: Int) {
        val preLengths = IntArray(PRETREE_NUM_ELEMENTS) { readBits(4) }
        val preTable = HuffmanTable.build(preLengths, PRETREE_TABLE_BITS)
        var i = start
        while (i < end) {
            val sym = decodeSymbol(preTable)
            when {
                sym < 17 -> {
                    var value = lengths[i] - sym
                    if (value < 0) value += 17
                    lengths[i++] = value
                }
                sym == 17 -> {
                    val run = 4 + readBits(4)
                    if (i + run > end) throw FirmwareFormatException("LZX tree RLE overflow (17)")
                    repeat(run) { lengths[i++] = 0 }
                }
                sym == 18 -> {
                    val run = 20 + readBits(5)
                    if (i + run > end) throw FirmwareFormatException("LZX tree RLE overflow (18)")
                    repeat(run) { lengths[i++] = 0 }
                }
                sym == 19 -> {
                    val run = 4 + readBits(1)
                    if (i + run > end) throw FirmwareFormatException("LZX tree RLE overflow (19)")
                    val delta = decodeSymbol(preTable)
                    if (delta >= 17) throw FirmwareFormatException("Invalid LZX repeat delta: $delta")
                    var value = lengths[i] - delta
                    if (value < 0) value += 17
                    repeat(run) { lengths[i++] = value }
                }
                else -> throw FirmwareFormatException("Invalid LZX pretree symbol: $sym")
            }
        }
    }

    private fun decodeCompressed(count: Int, aligned: Boolean) {
        val main = mainTable ?: throw FirmwareFormatException("Missing LZX main tree")
        val length = lengthTable ?: throw FirmwareFormatException("Missing LZX length tree")
        val alignedTree = if (aligned) alignedTable ?: throw FirmwareFormatException("Missing LZX aligned tree") else null

        var left = count
        while (left > 0) {
            val sym = decodeSymbol(main)
            if (sym < NUM_CHARS) {
                window[windowPos] = sym.toByte()
                windowPos = (windowPos + 1) and windowMask
                left--
            } else {
                val matchHeader = sym - NUM_CHARS
                var matchLen = matchHeader and 7
                if (matchLen == 7) {
                    matchLen += decodeSymbol(length)
                }
                matchLen += MIN_MATCH
                if (matchLen > left) {
                    throw FirmwareFormatException("LZX match crosses block or frame boundary ($matchLen > $left)")
                }

                val slot = matchHeader ushr 3
                val matchOffset = when (slot) {
                    0 -> r0
                    1 -> {
                        val tmp = r1
                        r1 = r0
                        r0 = tmp
                        tmp
                    }
                    2 -> {
                        val tmp = r2
                        r2 = r0
                        r0 = tmp
                        tmp
                    }
                    else -> {
                        val extra = EXTRA_BITS[slot]
                        val formatted = if (alignedTree != null && extra >= 3) {
                            val verbatim = readBits(extra - 3) shl 3
                            val alignedBits = decodeSymbol(alignedTree)
                            POSITION_BASE[slot] + verbatim + alignedBits
                        } else {
                            POSITION_BASE[slot] + (if (extra > 0) readBits(extra) else 0)
                        }
                        val offset = formatted - 2
                        r2 = r1
                        r1 = r0
                        r0 = offset
                        offset
                    }
                }
                if (matchOffset <= 0 || matchOffset > windowSize) {
                    throw FirmwareFormatException("Invalid LZX match offset: $matchOffset")
                }

                var src = (windowPos - matchOffset) and windowMask
                var dst = windowPos
                repeat(matchLen) {
                    window[dst] = window[src]
                    dst = (dst + 1) and windowMask
                    src = (src + 1) and windowMask
                }
                windowPos = dst
                left -= matchLen
            }
        }
    }

    private fun decodeUncompressed(count: Int) {
        if (inPos + count > inEnd) {
            throw FirmwareFormatException("Truncated LZX uncompressed block")
        }
        var dst = windowPos
        repeat(count) {
            window[dst] = input[inPos++]
            dst = (dst + 1) and windowMask
        }
        windowPos = dst
    }

    /**
     * Aligns the input stream for an LZX uncompressed block. Per the LZX specification, if the
     * bitstream is already on a 16-bit boundary, 16 bits of zero padding are skipped; otherwise
     * the remaining 1..15 bits of the current 16-bit word are discarded.
     */
    private fun alignForUncompressed() {
        when {
            bitsLeft == 0 -> {
                if (inPos + 2 > inEnd) throw FirmwareFormatException("Truncated LZX alignment padding")
                inPos += 2
            }
            bitsLeft in 1..16 -> {
                // 1..15: discard remainder of current word; 16: preloaded word is the 16-bit pad.
                bitsLeft = 0
                bitBuf = 0
            }
            else -> {
                // 17..32: one full preloaded word belongs after the alignment boundary; push it back.
                if (inPos < 2) throw FirmwareFormatException("Truncated LZX alignment padding")
                inPos -= 2
                bitsLeft = 0
                bitBuf = 0
            }
        }
    }

    private fun ensureBits(n: Int) {
        while (bitsLeft < n) {
            val lo = if (inPos < inEnd) input[inPos++].toInt() and 0xFF else 0
            val hi = if (inPos < inEnd) input[inPos++].toInt() and 0xFF else 0
            val word = lo or (hi shl 8)
            bitBuf = bitBuf or (word shl (16 - bitsLeft))
            bitsLeft += 16
        }
    }

    private fun readBits(n: Int): Int {
        if (n == 0) return 0
        if (n > 16) {
            val hi = readBits(n - 16)
            val lo = readBits(16)
            return (hi shl 16) or lo
        }
        ensureBits(n)
        val value = bitBuf ushr (32 - n)
        bitBuf = bitBuf shl n
        bitsLeft -= n
        return value
    }

    private fun decodeSymbol(table: HuffmanTable): Int {
        ensureBits(16)
        val fastBits = table.tableBits
        val fastIndex = bitBuf ushr (32 - fastBits)
        val fastEntry = table.fast[fastIndex]
        if (fastEntry >= 0) {
            val len = fastEntry and 0x1F
            bitBuf = bitBuf shl len
            bitsLeft -= len
            return fastEntry ushr 5
        }
        // Slow path for codes longer than tableBits (up to 16 bits).
        val code16 = bitBuf ushr 16
        for (len in (fastBits + 1)..MAX_CODE_BITS) {
            val maxCode = table.maxCode[len]
            if (maxCode < 0) continue
            val candidate = code16 ushr (16 - len)
            if (candidate <= maxCode) {
                val index = table.firstIndex[len] + (candidate - table.firstCode[len])
                bitBuf = bitBuf shl len
                bitsLeft -= len
                return table.symbols[index]
            }
        }
        throw FirmwareFormatException("Invalid LZX Huffman code")
    }

    private fun readIntLE(): Int {
        if (inPos + 4 > inEnd) throw FirmwareFormatException("Truncated LZX integer")
        val v = (input[inPos].toInt() and 0xFF) or
            ((input[inPos + 1].toInt() and 0xFF) shl 8) or
            ((input[inPos + 2].toInt() and 0xFF) shl 16) or
            ((input[inPos + 3].toInt() and 0xFF) shl 24)
        inPos += 4
        return v
    }

    private class HuffmanTable(
        val tableBits: Int,
        val fast: IntArray,
        val firstCode: IntArray,
        val maxCode: IntArray,
        val firstIndex: IntArray,
        val symbols: IntArray,
    ) {
        companion object {
            fun build(lengths: IntArray, tableBits: Int): HuffmanTable {
                val counts = IntArray(MAX_CODE_BITS + 1)
                var nonZero = 0
                for (len in lengths) {
                    if (len < 0 || len > MAX_CODE_BITS) {
                        throw FirmwareFormatException("Invalid Huffman code length: $len")
                    }
                    if (len > 0) {
                        counts[len]++
                        nonZero++
                    }
                }

                val fast = IntArray(1 shl tableBits) { -1 }
                val firstCode = IntArray(MAX_CODE_BITS + 1)
                val maxCode = IntArray(MAX_CODE_BITS + 1) { -1 }
                val firstIndex = IntArray(MAX_CODE_BITS + 1)
                val symbols = IntArray(nonZero)

                if (nonZero == 0) {
                    return HuffmanTable(tableBits, fast, firstCode, maxCode, firstIndex, symbols)
                }

                // Compute canonical starting codes and check the tree is not oversubscribed.
                var code = 0
                var index = 0
                for (len in 1..MAX_CODE_BITS) {
                    code = code shl 1
                    firstCode[len] = code
                    firstIndex[len] = index
                    if (counts[len] > 0) {
                        maxCode[len] = code + counts[len] - 1
                        code += counts[len]
                        index += counts[len]
                    }
                    if (code > (1 shl len)) {
                        throw FirmwareFormatException("Oversubscribed LZX Huffman tree")
                    }
                }

                // Populate sorted symbol list and fast lookup table.
                val nextIndex = firstIndex.copyOf()
                val nextCode = firstCode.copyOf()
                for (sym in lengths.indices) {
                    val len = lengths[sym]
                    if (len == 0) continue
                    val assignedCode = nextCode[len]++
                    symbols[nextIndex[len]++] = sym
                    if (len <= tableBits) {
                        val shift = tableBits - len
                        val start = assignedCode shl shift
                        val fill = 1 shl shift
                        val entry = (sym shl 5) or len
                        for (j in start until start + fill) {
                            fast[j] = entry
                        }
                    }
                }
                return HuffmanTable(tableBits, fast, firstCode, maxCode, firstIndex, symbols)
            }
        }
    }

    private companion object {
        const val MAX_FRAME_SIZE = 32768
        const val NUM_CHARS = 256
        const val NUM_SECONDARY_LENGTHS = 249
        const val MIN_MATCH = 2
        const val MAX_CODE_BITS = 16

        const val PRETREE_NUM_ELEMENTS = 20
        const val ALIGNED_NUM_ELEMENTS = 8
        const val PRETREE_TABLE_BITS = 6
        const val ALIGNED_TABLE_BITS = 7
        const val MAIN_TABLE_BITS = 12
        const val LENGTH_TABLE_BITS = 12

        const val BLOCK_INVALID = 0
        const val BLOCK_VERBATIM = 1
        const val BLOCK_ALIGNED = 2
        const val BLOCK_UNCOMPRESSED = 3

        val EXTRA_BITS = IntArray(51) { slot ->
            when {
                slot < 4 -> 0
                slot < 36 -> (slot / 2) - 1
                else -> 17
            }
        }

        val POSITION_BASE = IntArray(51).also { base ->
            var sum = 0
            for (i in base.indices) {
                base[i] = sum
                sum += 1 shl EXTRA_BITS[i]
            }
        }

        fun reverseIntelE8(buf: ByteArray, length: Int, framePos: Int, fileSize: Int) {
            val end = length - 10
            var i = 0
            while (i < end) {
                if (buf[i] == 0xE8.toByte()) {
                    val curPos = framePos + i
                    val absOff = (buf[i + 1].toInt() and 0xFF) or
                        ((buf[i + 2].toInt() and 0xFF) shl 8) or
                        ((buf[i + 3].toInt() and 0xFF) shl 16) or
                        ((buf[i + 4].toInt() and 0xFF) shl 24)
                    if (absOff >= -curPos && absOff < fileSize) {
                        val relOff = if (absOff >= 0) absOff - curPos else absOff + fileSize
                        buf[i + 1] = relOff.toByte()
                        buf[i + 2] = (relOff ushr 8).toByte()
                        buf[i + 3] = (relOff ushr 16).toByte()
                        buf[i + 4] = (relOff ushr 24).toByte()
                    }
                    i += 5
                } else {
                    i++
                }
            }
        }
    }
}
