package io.github.xerootg.zunelauncher.ui

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream

/**
 * Builds the smallest font file [FontFile] reads: the tables that name a face and give its
 * metrics, and an empty outline table. Not a font Android could draw with, which is what the
 * tests that need one stand in for with their own loader.
 */
object TestFonts {
    fun font(family: String, style: String, unitsPerEm: Int = 1000, lineAscent: Int = 800, windowsAscent: Int = 900, os2Length: Int = 78): ByteArray {
        val head = table(54) { it.putShort(18, unitsPerEm) }
        val hhea = table(36) { it.putShort(4, lineAscent) }
        // An old, short OS/2 table ends before the Windows ascent.
        val os2 = table(os2Length) { if (os2Length >= 76) it.putShort(74, windowsAscent) }
        val tables = sortedMapOf(
            "OS/2" to os2,
            "glyf" to ByteArray(4),
            "head" to head,
            "hhea" to hhea,
            "name" to names(1 to family, 2 to style),
        )
        val out = ByteArrayOutputStream()
        val data = DataOutputStream(out)
        data.writeInt(0x00010000)
        data.writeShort(tables.size)
        data.writeShort(0)
        data.writeShort(0)
        data.writeShort(0)
        var offset = 12 + tables.size * 16
        for ((tag, bytes) in tables) {
            data.writeBytes(tag)
            data.writeInt(0)
            data.writeInt(offset)
            data.writeInt(bytes.size)
            offset += bytes.size
        }
        tables.values.forEach(data::write)
        return out.toByteArray()
    }

    private class Table(val bytes: ByteArray) {
        fun putShort(at: Int, value: Int) {
            bytes[at] = (value shr 8).toByte()
            bytes[at + 1] = value.toByte()
        }
    }

    private fun table(size: Int, fill: (Table) -> Unit): ByteArray = Table(ByteArray(size)).also(fill).bytes

    /** A name table holding Windows English names, as most fonts do. */
    private fun names(vararg entries: Pair<Int, String>): ByteArray {
        val strings = entries.map { it.second.toByteArray(Charsets.UTF_16BE) }
        val out = ByteArrayOutputStream()
        val data = DataOutputStream(out)
        data.writeShort(0)
        data.writeShort(entries.size)
        data.writeShort(6 + entries.size * 12)
        var offset = 0
        entries.forEachIndexed { index, (id, _) ->
            data.writeShort(3)
            data.writeShort(1)
            data.writeShort(0x0409)
            data.writeShort(id)
            data.writeShort(strings[index].size)
            data.writeShort(offset)
            offset += strings[index].size
        }
        strings.forEach(data::write)
        return out.toByteArray()
    }
}
