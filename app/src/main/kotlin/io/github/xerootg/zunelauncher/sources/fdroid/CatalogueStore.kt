package io.github.xerootg.zunelauncher.sources.fdroid

import kotlinx.serialization.SerializationException
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

/**
 * The compact copy of the catalogue kept on the phone, one app to a line and the head last, in
 * [dir]. A new copy is written beside the old one and takes its place only when it is whole, so
 * a failed or cut-short read always leaves the last good copy. When the copy was last confirmed
 * current is kept apart, as it changes on days the catalogue does not.
 */
class CatalogueStore(private val dir: File) {
    private val file get() = File(dir, "catalogue.jsonl")
    private val checkedFile get() = File(dir, "checked")

    /** Starts a new copy; nothing changes until it is [CopyWriter.commit]ted. */
    fun begin(): CopyWriter {
        dir.mkdirs()
        return CopyWriter(File(dir, "catalogue.new"), file)
    }

    /**
     * The kept copy, or null when there is none or it cannot be read; reading it costs one pass
     * over the file, keeping only each app's [CatalogueEntry].
     */
    fun load(): Catalogue? {
        val source = file
        if (!source.isFile) return null
        return try {
            val entries = ArrayList<CatalogueEntry>()
            var head: CatalogueHead? = null
            eachLine(source) { offset, bytes ->
                val line = catalogueJson.decodeFromString(CatalogueLine.serializer(), bytes.toString(Charsets.UTF_8))
                line.head?.let { head = it }
                line.app?.let { entries += it.entry(offset, bytes.size) }
            }
            head?.let { Catalogue(it, entries) { entry -> read(source, entry) } }
        } catch (e: IOException) {
            null
        } catch (e: SerializationException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        }
    }

    /** When the copy was last confirmed current, in milliseconds since 1970, or null if never. */
    fun checkedAt(): Long? = try {
        checkedFile.readText().trim().toLongOrNull()
    } catch (e: IOException) {
        null
    }

    fun markChecked(at: Long) {
        dir.mkdirs()
        checkedFile.writeText(at.toString())
    }

    // One app read back in full from its place in the file; null if the file changed under it.
    private fun read(source: File, entry: CatalogueEntry): CatalogueApp? = try {
        RandomAccessFile(source, "r").use { raf ->
            val bytes = ByteArray(entry.length)
            raf.seek(entry.offset)
            raf.readFully(bytes)
            catalogueJson.decodeFromString(CatalogueLine.serializer(), bytes.toString(Charsets.UTF_8)).app?.takeIf { it.id == entry.id }
        }
    } catch (e: IOException) {
        null
    } catch (e: SerializationException) {
        null
    } catch (e: IllegalArgumentException) {
        null
    }

    /** A copy being written, an app at a time; the head goes last, then [commit] puts it in place. */
    class CopyWriter internal constructor(private val temp: File, private val target: File) {
        private val out = BufferedOutputStream(temp.outputStream())

        fun app(app: CatalogueApp) = line(CatalogueLine(app = app))

        fun commit(head: CatalogueHead) {
            line(CatalogueLine(head = head))
            out.close()
            if (!temp.renameTo(target)) throw IOException("cannot put the new copy in place")
        }

        /** Throws the unfinished copy away. */
        fun abandon() {
            runCatching { out.close() }
            temp.delete()
        }

        private fun line(line: CatalogueLine) {
            out.write(catalogueJson.encodeToString(CatalogueLine.serializer(), line).toByteArray())
            out.write('\n'.code)
        }
    }
}

private fun CatalogueApp.entry(offset: Long, length: Int) =
    CatalogueEntry(
        id, name, summary, icon, added, updated, categories, author, offset, length,
        update = version?.let { OfferedVersion(it.name, it.code, it.signers) },
        sourceCode = sourceCode,
    )

// Every line of [file] with the place it starts at, read a block at a time.
private inline fun eachLine(file: File, each: (Long, ByteArray) -> Unit) {
    file.inputStream().use { input ->
        val block = ByteArray(64 * 1024)
        val line = ByteArrayOutputStream()
        var place = 0L
        var start = 0L
        while (true) {
            val n = input.read(block)
            if (n < 0) break
            var from = 0
            for (i in 0 until n) {
                if (block[i] != '\n'.code.toByte()) continue
                line.write(block, from, i - from)
                if (line.size() > 0) each(start, line.toByteArray())
                line.reset()
                from = i + 1
                start = place + from
            }
            line.write(block, from, n - from)
            place += n
        }
        if (line.size() > 0) each(start, line.toByteArray())
    }
}
