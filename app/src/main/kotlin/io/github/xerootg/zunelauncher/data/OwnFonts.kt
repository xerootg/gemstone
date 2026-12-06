package io.github.xerootg.zunelauncher.data

import android.graphics.Typeface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import io.github.xerootg.zunelauncher.ui.FaceSlot
import io.github.xerootg.zunelauncher.ui.FontFile
import io.github.xerootg.zunelauncher.ui.FontFileInfo
import io.github.xerootg.zunelauncher.ui.ZuneFace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The font files the owner has given the launcher, one per [FaceSlot], each a copy in [dir] so
 * it keeps working whatever happens to the original. [dir] is in the app's no-backup storage:
 * the files are the owner's, not settings. A file is named by its slot and the time it was
 * added, so a replaced face never shares a name, and so a cached face, with the old one.
 * [canLoad] says whether Android can make a typeface of a file.
 */
class OwnFonts(private val dir: File, private val canLoad: (File) -> Boolean = ::androidCanLoad) {
    /** One stored file, and what it says it is; null [info] when it can no longer be loaded. */
    data class Stored(val file: File, val info: FontFileInfo?)

    /** What adding a file came to. */
    enum class Added { Kept, NotAFont }

    /** The stored files by slot. */
    var stored by mutableStateOf(read())
        private set

    /** The faces the stored files make, or null when there are none or one fails to load. */
    var face by mutableStateOf(faceOf(stored))
        private set

    /** Whether a stored file can no longer be loaded, in which case none of them are used. */
    val broken: Boolean get() = stored.isNotEmpty() && face == null

    /** The faces to draw with: these when the owner has [chosen] them and they all load, else the bundled ones. */
    fun faceFor(chosen: Boolean): ZuneFace = face?.takeIf { chosen } ?: ZuneFace.BuiltIn

    /**
     * Keeps [bytes] as the font for [slot], replacing the one there, once they are known to be
     * a single font Android can load; anything else changes nothing.
     */
    suspend fun add(slot: FaceSlot, bytes: ByteArray): Added {
        val kept = withContext(Dispatchers.IO) {
            val info = FontFile.read(bytes) ?: return@withContext null
            dir.mkdirs()
            var stamp = System.currentTimeMillis()
            while (File(dir, "${slot.name}-$stamp$SUFFIX").exists()) stamp++
            val file = File(dir, "${slot.name}-$stamp$SUFFIX")
            file.writeBytes(bytes)
            if (!canLoad(file)) {
                file.delete()
                return@withContext null
            }
            Stored(file, info)
        } ?: return Added.NotAFont
        val old = stored[slot]
        update(stored + (slot to kept))
        old?.file?.delete()
        return Added.Kept
    }

    /** Deletes every stored file; the launcher is back on its own typeface. */
    fun removeAll() {
        // The faces are let go of before their files go, leftovers of an interrupted replace with them.
        update(emptyMap())
        dir.listFiles()?.forEach { it.delete() }
    }

    private fun update(next: Map<FaceSlot, Stored>) {
        stored = next
        face = faceOf(next)
    }

    /** The newest file of each slot, checked as when it was added; older ones are left over from an interrupted replace. */
    private fun read(): Map<FaceSlot, Stored> {
        val files = dir.listFiles()?.filter { it.name.endsWith(SUFFIX) }.orEmpty()
        return FaceSlot.entries.mapNotNull { slot ->
            val file = files.filter { it.name.startsWith("${slot.name}-") }.maxByOrNull { it.name.removeSuffix(SUFFIX).substringAfter('-').toLongOrNull() ?: 0L }
                ?: return@mapNotNull null
            val info = runCatching { FontFile.read(file.readBytes()) }.getOrNull()?.takeIf { canLoad(file) }
            slot to Stored(file, info)
        }.toMap()
    }

    private companion object {
        const val SUFFIX = ".font"

        /**
         * Every slot drawn from the nearest stored file; the black weight from the bold slot's, as
         * with the bundled faces. A face made of a file loads it at once, so one that fails to
         * load here gives no faces rather than stopping the launcher.
         */
        fun faceOf(stored: Map<FaceSlot, Stored>): ZuneFace? {
            if (stored.isEmpty() || stored.values.any { it.info == null }) return null
            val pick = FaceSlot.entries.associateWith { stored.getValue(FaceSlot.nearest(it, stored.keys)!!) }
            val fonts = runCatching {
                FaceSlot.entries.map { Font(pick.getValue(it).file, it.weight) } + Font(pick.getValue(FaceSlot.Bold).file, FontWeight.Black)
            }.getOrNull() ?: return null
            return ZuneFace(FontFamily(fonts), pick.mapValues { it.value.info!!.ascent })
        }
    }
}

/** Whether Android makes a typeface of [file]; it gives none for a file it cannot use. */
private fun androidCanLoad(file: File): Boolean = runCatching { Typeface.Builder(file).build() != null }.getOrDefault(false)
