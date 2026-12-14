package io.github.xerootg.gemstone.data

import android.content.Context
import android.graphics.Typeface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.AndroidFont
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontLoadingStrategy
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import io.github.xerootg.gemstone.firmware.ZuneFirmwareFonts
import io.github.xerootg.gemstone.ui.FaceSlot
import io.github.xerootg.gemstone.ui.FontFile
import io.github.xerootg.gemstone.ui.FontFileInfo
import io.github.xerootg.gemstone.ui.GemFace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream

/**
 * The font files the owner has given the launcher, one per [FaceSlot], each a copy in [dir] so
 * it keeps working whatever happens to the original. [dir] is in the app's no-backup storage:
 * the files are the owner's, not settings. A file is named by its slot and the time it was
 * added, so a replaced face never shares a name with the old one.
 *
 * Nothing here touches the files until [load] is called, and all reading, checking and making
 * of typefaces happens off the main thread: only the finished [stored] and [face] are published
 * on it. [load] turns a file into a typeface, null for one Android cannot use; each file is made
 * into one once, and drawing never loads a file again.
 */
class OwnFonts(private val dir: File, private val load: (File) -> Typeface? = ::androidLoad) {
    /** One stored file, and what it says it is; null [info] when it can no longer be loaded. */
    data class Stored(val file: File, val info: FontFileInfo?)

    /** What adding a file came to. */
    enum class Added { Kept, NotAFont, Unreadable }

    /** The stored files by slot; empty until [ready]. */
    var stored by mutableStateOf(emptyMap<FaceSlot, Stored>())
        private set

    /** The faces the stored files make, or null when there are none or one fails to load. */
    var face by mutableStateOf<GemFace?>(null)
        private set

    /** Whether the stored files have been read, so [stored] and [face] say what is on the phone. */
    var ready by mutableStateOf(false)
        private set

    /** Whether a firmware font import is currently running. */
    var importing by mutableStateOf(false)
        private set

    /** The result line of the most recent firmware font import, or null before one has run or after clearing. */
    var firmwareStatus by mutableStateOf<String?>(null)
        private set

    fun clearFirmwareStatus() {
        firmwareStatus = null
    }

    /** Whether a stored file can no longer be loaded, in which case none of them are used. */
    val broken: Boolean get() = stored.isNotEmpty() && face == null

    /** The faces to draw with: these when the owner has [chosen] them and they all load, else the bundled ones. */
    fun faceFor(chosen: Boolean): GemFace = face?.takeIf { chosen } ?: GemFace.BuiltIn

    // One change at a time; [faces] is only touched while it is held.
    private val lock = Mutex()

    /** The typeface made of each stored file that loads, so a later change does not load it again. */
    private var faces = emptyMap<File, OwnFace>()

    /** Reads the stored files once; later calls return at once. */
    suspend fun load() = lock.withLock { readOnce() }

    /**
     * Copies what [source] opens as the font for [slot], replacing the one there, once it is
     * known to be a single font Android can load; anything else changes nothing. The copy is
     * finished, or undone, even when the caller goes away part way: it is written under a
     * name [load] clears away, and takes the slot's name only once it is kept.
     */
    suspend fun add(slot: FaceSlot, source: () -> InputStream?): Added = withContext(NonCancellable) {
        lock.withLock {
            readOnce()
            val old = stored[slot]?.file
            val outcome = withContext(Dispatchers.IO) { keep(slot, source) }
            publish(outcome.opened ?: return@withLock outcome.added)
            if (old != null) withContext(Dispatchers.IO) { old.delete() }
            Added.Kept
        }
    }

    /**
     * Replaces every stored font atomically with [entries] once every entry is verified as a
     * single font Android can load; if any entry fails, nothing changes and no partial files remain.
     */
    suspend fun replaceAll(entries: Map<FaceSlot, ByteArray>): Added = withContext(NonCancellable) {
        lock.withLock {
            readOnce()
            if (entries.isEmpty()) return@withLock Added.NotAFont
            val oldFiles = stored.values.map { it.file }.toSet()
            val outcome = withContext(Dispatchers.IO) { keepAll(entries) }
            publish(outcome.opened ?: return@withLock outcome.added)
            val keptFiles = outcome.opened.stored.values.map { it.file }.toSet()
            withContext(Dispatchers.IO) { (oldFiles - keptFiles).forEach { it.delete() } }
            Added.Kept
        }
    }

    /**
     * Extracts all six UI fonts from a Zune HD firmware stream, stores them atomically, and calls
     * [onImported] on the main thread once they are active. Runs non-cancellably under [lock] so
     * leaving the settings page mid-import never splits font storage from selecting them.
     */
    suspend fun importZuneFirmware(
        workDir: File,
        source: () -> InputStream?,
        onImported: () -> Unit = {},
    ) = withContext(NonCancellable) {
        lock.withLock {
            withContext(Dispatchers.Main.immediate) {
                importing = true
                firmwareStatus = null
            }
            val status = try {
                readOnce()
                when (val extracted = withContext(Dispatchers.IO) { ZuneFirmwareFonts.extract(workDir, source) }) {
                    ZuneFirmwareFonts.Result.Unreadable ->
                        "that file could not be read or is too large, so nothing changed."
                    is ZuneFirmwareFonts.Result.InvalidFirmware ->
                        "not a valid zune hd firmware (${extracted.reason}; sha-256 ${extracted.sha256.take(16)}…), so nothing changed."
                    is ZuneFirmwareFonts.Result.MissingFonts ->
                        "missing fonts (${extracted.missing.joinToString(", ")}; sha-256 ${extracted.sha256.take(16)}…), so nothing changed."
                    is ZuneFirmwareFonts.Result.Ready -> {
                        val oldFiles = stored.values.map { it.file }.toSet()
                        val outcome = withContext(Dispatchers.IO) {
                            keepAll(extracted.fonts.mapValues { it.value.bytes })
                        }
                        val opened = outcome.opened
                        if (opened == null) {
                            when (outcome.added) {
                                Added.NotAFont -> "extracted fonts could not be loaded by android, so nothing changed."
                                Added.Unreadable, Added.Kept -> "extracted fonts could not be saved, so nothing changed."
                            }
                        } else {
                            publish(opened)
                            val keptFiles = opened.stored.values.map { it.file }.toSet()
                            withContext(Dispatchers.IO) { (oldFiles - keptFiles).forEach { it.delete() } }
                            withContext(Dispatchers.Main.immediate) { onImported() }
                            formatFirmwareImportSuccess(extracted)
                        }
                    }
                }
            } finally {
                withContext(Dispatchers.Main.immediate) { importing = false }
            }
            withContext(Dispatchers.Main.immediate) { firmwareStatus = status }
        }
    }

    /** Deletes every stored file; the launcher is back on its own typeface. */
    suspend fun removeAll() = withContext(NonCancellable) {
        lock.withLock {
            // The faces are let go of before their files go.
            publish(Opened(emptyMap(), null, emptyMap()))
            withContext(Dispatchers.IO) { dir.listFiles()?.forEach { it.delete() } }
        }
    }

    private suspend fun readOnce() {
        if (ready) return
        publish(withContext(Dispatchers.IO) { open(scan()) })
    }

    private suspend fun publish(opened: Opened) {
        faces = opened.faces
        withContext(Dispatchers.Main.immediate) {
            stored = opened.stored
            face = opened.face
            ready = true
        }
    }

    /** What [keep] came to, and, when the file is kept, the stored files with it in. */
    private class Outcome(val added: Added, val opened: Opened? = null)

    /** Writes, checks and loads all [entries] together; removes every written file if any fails. */
    private fun keepAll(entries: Map<FaceSlot, ByteArray>): Outcome {
        dir.mkdirs()
        for ((_, bytes) in entries) {
            if (bytes.size > MAX_FONT_BYTES) return Outcome(Added.Unreadable)
            if (FontFile.read(bytes) == null) return Outcome(Added.NotAFont)
        }
        val written = LinkedHashMap<FaceSlot, File>()
        var committed = false
        try {
            var stamp = System.currentTimeMillis()
            for ((slot, bytes) in entries) {
                val part = File(dir, "${slot.name}$PART")
                try {
                    part.writeBytes(bytes)
                    while (File(dir, "${slot.name}-$stamp$SUFFIX").exists()) stamp++
                    val file = File(dir, "${slot.name}-$stamp$SUFFIX")
                    if (!part.renameTo(file)) return Outcome(Added.Unreadable)
                    written[slot] = file
                } finally {
                    part.delete()
                }
            }
            val opened = open(written)
            if (opened.face == null || opened.stored.values.any { it.info == null }) {
                return Outcome(Added.NotAFont)
            }
            committed = true
            return Outcome(Added.Kept, opened)
        } catch (_: IOException) {
            return Outcome(Added.Unreadable)
        } finally {
            if (!committed) written.values.forEach { it.delete() }
        }
    }

    /** Copies, checks and stores the font [source] gives for [slot]. */
    private fun keep(slot: FaceSlot, source: () -> InputStream?): Outcome {
        dir.mkdirs()
        val part = File(dir, "${slot.name}$PART")
        try {
            if (!copy(source, part)) return Outcome(Added.Unreadable)
            if (FontFile.read(part) == null) return Outcome(Added.NotAFont)
            var stamp = System.currentTimeMillis()
            while (File(dir, "${slot.name}-$stamp$SUFFIX").exists()) stamp++
            val file = File(dir, "${slot.name}-$stamp$SUFFIX")
            if (!part.renameTo(file)) return Outcome(Added.Unreadable)
            val opened = open(stored.mapValues { it.value.file } + (slot to file))
            if (opened.stored[slot]?.info == null) {
                file.delete()
                return Outcome(Added.NotAFont)
            }
            return Outcome(Added.Kept, opened)
        } finally {
            part.delete()
        }
    }

    /** Copies [source] to [to], refusing anything larger than a font file is; false when it cannot be read or written. */
    private fun copy(source: () -> InputStream?, to: File): Boolean = try {
        source()?.use { input ->
            to.outputStream().use { output ->
                val chunk = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    val read = input.read(chunk)
                    if (read < 0) break
                    total += read
                    if (total > MAX_FONT_BYTES) return false
                    output.write(chunk, 0, read)
                }
            }
            true
        } ?: false
    } catch (_: IOException) {
        false
    } catch (_: SecurityException) {
        false
    }

    /**
     * The newest file of each slot. Older ones are left over from an interrupted replace, and a
     * part-written copy from one that never finished: both are deleted here.
     */
    private fun scan(): Map<FaceSlot, File> {
        val files = dir.listFiles().orEmpty()
        files.filter { it.name.endsWith(PART) }.forEach { it.delete() }
        val kept = files.filter { it.name.endsWith(SUFFIX) }
        return FaceSlot.entries.mapNotNull { slot ->
            val mine = kept.filter { it.name.startsWith("${slot.name}-") }
                .sortedByDescending { it.name.removeSuffix(SUFFIX).substringAfter('-').toLongOrNull() ?: 0L }
            mine.drop(1).forEach { it.delete() }
            mine.firstOrNull()?.let { slot to it }
        }.toMap()
    }

    /** The stored files and faces [files] make, each read and loaded once, or taken from [faces]. */
    private fun open(files: Map<FaceSlot, File>): Opened {
        val loaded = files.values.toSet().associateWith { file ->
            faces[file] ?: FontFile.read(file)?.let { info -> runCatching { load(file) }.getOrNull()?.let { OwnFace(info, it) } }
        }
        val stored = files.mapValues { (_, file) -> Stored(file, loaded[file]?.info) }
        val bySlot = files.mapValues { loaded[it.value] }
        return Opened(stored, faceOf(bySlot), loaded.mapNotNull { (file, face) -> face?.let { file to it } }.toMap())
    }

    private class Opened(val stored: Map<FaceSlot, Stored>, val face: GemFace?, val faces: Map<File, OwnFace>)

    private companion object {
        const val SUFFIX = ".font"
        const val PART = ".part"

        /** The largest font file taken. */
        const val MAX_FONT_BYTES = 48L * 1024 * 1024

        /**
         * Every slot drawn from the nearest stored face; [GemFace.hasBlack] is true when the owner
         * supplied a dedicated black face. None when nothing is stored or one does not load.
         */
        fun faceOf(bySlot: Map<FaceSlot, OwnFace?>): GemFace? {
            if (bySlot.isEmpty() || bySlot.values.any { it == null }) return null
            val pick = FaceSlot.entries.associateWith { bySlot.getValue(FaceSlot.nearest(it, bySlot.keys)!!)!! }
            val fonts = FaceSlot.entries.map { LoadedFont(pick.getValue(it).typeface, it.weight) }
            return GemFace(
                FontFamily(fonts),
                pick.mapValues { it.value.info.ascent },
                hasBlack = bySlot[FaceSlot.Black] != null,
            )
        }
    }
}

/** Formats the user-visible verification status after a successful Zune HD firmware font import. */
internal fun formatFirmwareImportSuccess(result: ZuneFirmwareFonts.Result.Ready): String {
    val short = result.firmwareSha256.take(16)
    return when {
        result.matchedVersion != null && result.allFontHashesMatch ->
            "imported 6 fonts from zune hd ${result.matchedVersion} (sha-256 verified)."
        result.allFontHashesMatch ->
            "imported 6 fonts (font sha-256 verified; file sha-256 $short…)."
        else ->
            "imported 6 fonts (sha-256 did not match ${ZuneFirmwareFonts.EXPECTED_VERSION}; file sha-256 $short…)."
    }
}

/** One of the owner's files, as it names itself and as the typeface made of it. */
private class OwnFace(val info: FontFileInfo, val typeface: Typeface)

/**
 * A face whose typeface is already made, so laying out text with it never loads a file on the
 * main thread. No variation axis is set: a variable font is drawn as the file's own default
 * instance whatever weight it stands in for, as a weight drawn from another's face is that face.
 */
private class LoadedFont(val typeface: Typeface, override val weight: FontWeight) :
    AndroidFont(FontLoadingStrategy.Blocking, LoadedFontLoader, FontVariation.Settings()) {
    override val style: FontStyle = FontStyle.Normal
}

private object LoadedFontLoader : AndroidFont.TypefaceLoader {
    override fun loadBlocking(context: Context, font: AndroidFont): Typeface = (font as LoadedFont).typeface

    override suspend fun awaitLoad(context: Context, font: AndroidFont): Typeface = (font as LoadedFont).typeface
}

/** The typeface Android makes of [file]; it gives none for a file it cannot use. */
private fun androidLoad(file: File): Typeface? = runCatching { Typeface.Builder(file).build() }.getOrNull()
