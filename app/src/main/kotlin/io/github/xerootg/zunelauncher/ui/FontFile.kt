package io.github.xerootg.zunelauncher.ui

import java.nio.BufferUnderflowException
import java.nio.ByteBuffer

/**
 * What the launcher needs to know of one font file before it trusts it: the names the file
 * gives itself, to show the owner what they picked, and the face's ascent in ems, which decides
 * where a line of it hangs below the top of its box.
 */
data class FontFileInfo(val family: String, val style: String, val ascent: Float) {
    /** How the face is named to the owner: "family style", or the family alone for its plain style. */
    val label: String get() = if (style.isEmpty() || style.equals("regular", ignoreCase = true)) family else "$family $style"
}

/**
 * Reads the tables of a TrueType or OpenType file that say what it is. Only single fonts are
 * read: a collection, or anything that is not a font, gives null, as does a file whose tables
 * point outside it.
 */
object FontFile {
    /**
     * Reads [bytes]; null for anything that is not a single, whole font. The ascent is the
     * Windows ascent the file states for laying out lines, or its line ascent where it gives
     * none, over its units per em.
     */
    fun read(bytes: ByteArray): FontFileInfo? = try {
        parse(ByteBuffer.wrap(bytes))
    } catch (_: BufferUnderflowException) {
        null
    } catch (_: IndexOutOfBoundsException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    private const val TRUE_TYPE = 0x00010000
    private const val APPLE_TRUE_TYPE = 0x74727565 // "true"
    private const val OPEN_TYPE = 0x4F54544F // "OTTO"

    private fun parse(buffer: ByteBuffer): FontFileInfo? {
        val tag = buffer.getInt(0)
        if (tag != TRUE_TYPE && tag != APPLE_TRUE_TYPE && tag != OPEN_TYPE) return null
        val count = buffer.getShort(4).toInt() and 0xFFFF
        val tables = HashMap<String, Int>()
        for (index in 0 until count) {
            val record = 12 + index * 16
            val name = String(ByteArray(4) { buffer.get(record + it) }, Charsets.US_ASCII)
            val offset = buffer.getInt(record + 8)
            val length = buffer.getInt(record + 12)
            require(offset >= 0 && length >= 0 && offset.toLong() + length <= buffer.limit())
            tables[name] = offset
        }
        val head = tables["head"] ?: return null
        val hhea = tables["hhea"] ?: return null
        val names = tables["name"] ?: return null
        // A real font needs outlines of one kind or the other.
        if ("glyf" !in tables && "CFF " !in tables && "CFF2" !in tables) return null
        val unitsPerEm = buffer.getShort(head + 18).toInt() and 0xFFFF
        if (unitsPerEm == 0) return null
        val lineAscent = buffer.getShort(hhea + 4).toInt()
        val windowsAscent = tables["OS/2"]?.let { buffer.getShort(it + 74).toInt() and 0xFFFF } ?: 0
        val family = name(buffer, names, 16) ?: name(buffer, names, 1) ?: return null
        val style = name(buffer, names, 17) ?: name(buffer, names, 2).orEmpty()
        return FontFileInfo(family, style, (if (windowsAscent > 0) windowsAscent else lineAscent).toFloat() / unitsPerEm)
    }

    /**
     * The name [id] from the name table at [table], in English where the file has it: Windows
     * names (UTF-16) first, then Unicode, then the old Macintosh ones (read as Latin-1, close
     * enough for a family name).
     */
    private fun name(buffer: ByteBuffer, table: Int, id: Int): String? {
        val count = buffer.getShort(table + 2).toInt() and 0xFFFF
        val strings = table + (buffer.getShort(table + 4).toInt() and 0xFFFF)
        var best: Pair<Int, String>? = null
        for (index in 0 until count) {
            val record = table + 6 + index * 12
            if ((buffer.getShort(record + 6).toInt() and 0xFFFF) != id) continue
            val platform = buffer.getShort(record).toInt() and 0xFFFF
            val language = buffer.getShort(record + 4).toInt() and 0xFFFF
            val rank = when {
                platform == 3 && language == 0x0409 -> 0
                platform == 3 -> 1
                platform == 0 -> 2
                platform == 1 && language == 0 -> 3
                else -> continue
            }
            if (best != null && best.first <= rank) continue
            val length = buffer.getShort(record + 8).toInt() and 0xFFFF
            val start = strings + (buffer.getShort(record + 10).toInt() and 0xFFFF)
            val raw = ByteArray(length) { buffer.get(start + it) }
            val text = String(raw, if (platform == 1) Charsets.ISO_8859_1 else Charsets.UTF_16BE).trim()
            if (text.isNotEmpty()) best = rank to text
        }
        return best?.second
    }
}
