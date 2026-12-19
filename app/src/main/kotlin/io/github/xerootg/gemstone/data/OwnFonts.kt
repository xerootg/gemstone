package io.github.xerootg.gemstone.data

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily as PlatformFontFamily
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.AndroidFont
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontLoadingStrategy
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import io.github.xerootg.gemstone.firmware.FirmwareChromeAsset
import io.github.xerootg.gemstone.firmware.ZuneFirmwareFonts
import io.github.xerootg.gemstone.ui.FaceSlot
import io.github.xerootg.gemstone.ui.FirmwareChrome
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
 * The font files and optional firmware glow textures the owner has given the launcher, one font
 * per [FaceSlot] plus optional CJK fallback faces and soft glow PNGs, each a copy in [dir] so
 * they keep working whatever happens to the original. [dir] is in the app's no-backup storage:
 * the files are the owner's, not settings.
 *
 * Nothing here touches the files until [load] is called, and all reading, checking and making
 * of typefaces and bitmaps happens off the main thread: only the finished [stored], [face] and
 * [chrome] are published on it.
 */
class OwnFonts internal constructor(
    private val dir: File,
    private val loadWithFallbacks: (File, List<File>) -> Typeface?,
    private val decodeImage: (File) -> ImageBitmap?,
) {
    constructor(dir: File) : this(dir, ::androidLoadWithFallbacks, ::androidDecodeImage)

    /** Constructor for callers and tests that customize single-file typeface loading. */
    constructor(dir: File, load: (File) -> Typeface?) : this(dir, { file, _ -> load(file) }, ::androidDecodeImage)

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

    /** Optional soft glow textures extracted from a Zune HD firmware package. */
    var chrome by mutableStateOf(FirmwareChrome.None)
        private set

    /** How many optional CJK fallback fonts are stored alongside the primary slots. */
    var fallbackCount by mutableStateOf(0)
        private set

    /** Whether the stored files have been read, so [stored], [face] and [chrome] reflect disk. */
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

    /** The firmware glow textures to draw with: these when the owner has [chosen] their own fonts, else none. */
    fun chromeFor(chosen: Boolean): FirmwareChrome = if (chosen) chrome else FirmwareChrome.None

    // One change at a time; [faces] and [fallbackFiles] are only touched while it is held.
    private val lock = Mutex()

    /** The typeface made of each stored file that loads, so a later change does not load it again. */
    private var faces = emptyMap<File, OwnFace>()

    /** Stored valid CJK fallback font files currently chained behind every primary face. */
    private var fallbackFiles = emptyList<File>()

    /** All tracked fallback files on disk (including corrupt ones) so replaceAll cleans them up off-main. */
    private var trackedFallbackFiles = emptyList<File>()

    /** All tracked firmware chrome files on disk, held in memory so main-thread code never calls listFiles(). */
    private var trackedChromeFiles = emptyMap<FirmwareChromeAsset, File>()

    /** Reads the stored files once; later calls return at once. */
    suspend fun load() = lock.withLock { readOnce() }

    /**
     * Copies what [source] opens as the font for [slot], replacing the one there, once it is
     * known to be a single font Android can load; anything else changes nothing.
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
            val oldFiles = allTrackedFiles()
            val outcome = withContext(Dispatchers.IO) { keepAll(entries, emptyMap(), emptyMap()) }
            val opened = outcome.opened ?: return@withLock outcome.added
            publish(opened)
            val keptFiles = opened.allFiles()
            withContext(Dispatchers.IO) { (oldFiles - keptFiles).forEach { it.delete() } }
            Added.Kept
        }
    }

    /**
     * Extracts all six UI fonts (plus optional CJK fallbacks and soft glow chrome) from a Zune HD
     * firmware stream, stores them atomically, and calls [onImported] on the main thread once they
     * are active. Runs non-cancellably under [lock] so leaving the settings page mid-import never
     * splits asset storage from selecting them.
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
                        val oldFiles = allTrackedFiles()
                        val outcome = withContext(Dispatchers.IO) {
                            keepAll(
                                entries = extracted.fonts.mapValues { it.value.bytes },
                                fallbacks = extracted.fallbackFonts.associate { it.key to it.bytes },
                                chromeAssets = extracted.chrome.mapValues { it.value.bytes },
                            )
                        }
                        val opened = outcome.opened
                        if (opened == null) {
                            when (outcome.added) {
                                Added.NotAFont -> "extracted fonts could not be loaded by android, so nothing changed."
                                Added.Unreadable, Added.Kept -> "extracted fonts could not be saved, so nothing changed."
                            }
                        } else {
                            publish(opened)
                            val keptFiles = opened.allFiles()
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

    /** Deletes every stored font, fallback and firmware glow texture; the launcher returns to Selawik. */
    suspend fun removeAll() = withContext(NonCancellable) {
        lock.withLock {
            publish(Opened(emptyMap(), null, emptyMap(), emptyList(), emptyList(), emptyMap(), FirmwareChrome.None))
            withContext(Dispatchers.IO) {
                dir.listFiles()?.forEach { file ->
                    if (file.isDirectory) file.deleteRecursively() else file.delete()
                }
            }
        }
    }

    private fun allTrackedFiles(): Set<File> =
        stored.values.map { it.file }.toSet() + trackedFallbackFiles + trackedChromeFiles.values

    private suspend fun readOnce() {
        if (ready) return
        publish(withContext(Dispatchers.IO) {
            val scanned = scan()
            val fallbacks = scanFallbacks()
            val chromeFiles = scanChrome()
            open(scanned, fallbacks, chromeFiles, reuseCache = false, existingChrome = null)
        })
    }

    private suspend fun publish(opened: Opened) {
        faces = opened.faces
        fallbackFiles = opened.fallbacks
        trackedFallbackFiles = opened.allFallbackFiles
        trackedChromeFiles = opened.chromeFiles
        withContext(Dispatchers.Main.immediate) {
            stored = opened.stored
            face = opened.face
            chrome = opened.chrome
            fallbackCount = opened.fallbacks.size
            ready = true
        }
    }

    /** What [keep] or [keepAll] came to, and, when kept, the opened state with it in. */
    private class Outcome(val added: Added, val opened: Opened? = null)

    /** Writes, checks and loads all [entries], optional [fallbacks], and optional [chromeAssets] together. */
    private fun keepAll(
        entries: Map<FaceSlot, ByteArray>,
        fallbacks: Map<String, ByteArray>,
        chromeAssets: Map<FirmwareChromeAsset, ByteArray>,
    ): Outcome {
        dir.mkdirs()
        for ((_, bytes) in entries) {
            if (bytes.size > MAX_FONT_BYTES) return Outcome(Added.Unreadable)
            if (FontFile.read(bytes) == null) return Outcome(Added.NotAFont)
        }
        val writtenSlots = LinkedHashMap<FaceSlot, File>()
        val writtenFallbacks = ArrayList<File>()
        val writtenChrome = LinkedHashMap<FirmwareChromeAsset, File>()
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
                    writtenSlots[slot] = file
                } finally {
                    part.delete()
                }
            }
            for ((key, bytes) in fallbacks) {
                if (bytes.size > MAX_FONT_BYTES || FontFile.read(bytes) == null) continue
                val part = File(dir, "$FALLBACK_PREFIX$key$PART")
                try {
                    part.writeBytes(bytes)
                    while (File(dir, "$FALLBACK_PREFIX$key-$stamp$SUFFIX").exists()) stamp++
                    val file = File(dir, "$FALLBACK_PREFIX$key-$stamp$SUFFIX")
                    if (part.renameTo(file)) writtenFallbacks += file
                } finally {
                    part.delete()
                }
            }
            for ((asset, bytes) in chromeAssets) {
                val part = File(dir, "$CHROME_PREFIX${asset.name}$PART")
                try {
                    part.writeBytes(bytes)
                    while (File(dir, "$CHROME_PREFIX${asset.name}-$stamp$CHROME_SUFFIX").exists()) stamp++
                    val file = File(dir, "$CHROME_PREFIX${asset.name}-$stamp$CHROME_SUFFIX")
                    if (part.renameTo(file)) writtenChrome[asset] = file
                } finally {
                    part.delete()
                }
            }
            val opened = open(writtenSlots, writtenFallbacks, writtenChrome, reuseCache = false, existingChrome = null)
            if (opened.face == null || opened.stored.values.any { it.info == null }) {
                return Outcome(Added.NotAFont)
            }
            committed = true
            return Outcome(Added.Kept, opened)
        } catch (_: IOException) {
            return Outcome(Added.Unreadable)
        } finally {
            if (!committed) {
                writtenSlots.values.forEach { it.delete() }
                writtenFallbacks.forEach { it.delete() }
                writtenChrome.values.forEach { it.delete() }
            }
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
            val opened = open(
                files = stored.mapValues { it.value.file } + (slot to file),
                fallbacks = trackedFallbackFiles,
                chromeFiles = trackedChromeFiles,
                reuseCache = true,
                existingChrome = chrome,
            )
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

    /** The newest stored CJK fallback font for each expected language key, clearing older leftovers. */
    private fun scanFallbacks(): List<File> {
        val kept = dir.listFiles().orEmpty().filter { it.name.startsWith(FALLBACK_PREFIX) && it.name.endsWith(SUFFIX) }
        return ZuneFirmwareFonts.ExpectedFallbackFonts.mapNotNull { expected ->
            val prefix = "$FALLBACK_PREFIX${expected.key}-"
            val mine = kept.filter { it.name.startsWith(prefix) }
                .sortedByDescending { it.name.removeSuffix(SUFFIX).substringAfterLast('-').toLongOrNull() ?: 0L }
            mine.drop(1).forEach { it.delete() }
            mine.firstOrNull()
        }
    }

    /** The newest stored firmware glow PNG for each asset, clearing older leftovers. */
    private fun scanChrome(): Map<FirmwareChromeAsset, File> {
        val kept = dir.listFiles().orEmpty().filter { it.name.startsWith(CHROME_PREFIX) && it.name.endsWith(CHROME_SUFFIX) }
        return FirmwareChromeAsset.entries.mapNotNull { asset ->
            val prefix = "$CHROME_PREFIX${asset.name}-"
            val mine = kept.filter { it.name.startsWith(prefix) }
                .sortedByDescending { it.name.removeSuffix(CHROME_SUFFIX).substringAfterLast('-').toLongOrNull() ?: 0L }
            mine.drop(1).forEach { it.delete() }
            mine.firstOrNull()?.let { asset to it }
        }.toMap()
    }

    /** The stored files, faces and chrome [files]/[fallbacks]/[chromeFiles] make. */
    private fun open(
        files: Map<FaceSlot, File>,
        fallbacks: List<File>,
        chromeFiles: Map<FirmwareChromeAsset, File>,
        reuseCache: Boolean,
        existingChrome: FirmwareChrome?,
    ): Opened {
        val validFallbacks = fallbacks.filter { it.isFile && FontFile.read(it) != null }
        // Pre-build platform fallback FontFamilies once per open() instead of re-parsing 12 MiB of CJK tables per slot.
        val prebuiltFallbacks = if (loadWithFallbacks === ::androidLoadWithFallbacks && validFallbacks.isNotEmpty()) {
            buildPlatformFallbacks(validFallbacks)
        } else {
            null
        }
        val loaded = files.values.toSet().associateWith { file ->
            (if (reuseCache) faces[file] else null)
                ?: FontFile.read(file)?.let { info ->
                    val tf = runCatching {
                        if (prebuiltFallbacks != null) {
                            androidLoadWithPrebuiltFallbacks(file, prebuiltFallbacks)
                        } else {
                            loadWithFallbacks(file, validFallbacks)
                        }
                    }.getOrNull()
                    tf?.let { OwnFace(info, it) }
                }
        }
        val stored = files.mapValues { (_, file) -> Stored(file, loaded[file]?.info) }
        val bySlot = files.mapValues { loaded[it.value] }
        val decodedChrome = when {
            existingChrome != null -> existingChrome
            chromeFiles.isEmpty() -> FirmwareChrome.None
            else -> FirmwareChrome(
                timelineGlow = chromeFiles[FirmwareChromeAsset.TimelineGlow]?.let { runCatching { decodeImage(it) }.getOrNull() },
                starHalo = chromeFiles[FirmwareChromeAsset.StarHalo]?.let { runCatching { decodeImage(it) }.getOrNull() },
                photoHighlight = chromeFiles[FirmwareChromeAsset.PhotoHighlight]?.let { runCatching { decodeImage(it) }.getOrNull() },
            )
        }
        return Opened(
            stored = stored,
            face = faceOf(bySlot),
            faces = loaded.mapNotNull { (file, face) -> face?.let { file to it } }.toMap(),
            fallbacks = validFallbacks,
            allFallbackFiles = fallbacks,
            chromeFiles = chromeFiles,
            chrome = decodedChrome,
        )
    }

    private class Opened(
        val stored: Map<FaceSlot, Stored>,
        val face: GemFace?,
        val faces: Map<File, OwnFace>,
        val fallbacks: List<File>,
        val allFallbackFiles: List<File>,
        val chromeFiles: Map<FirmwareChromeAsset, File>,
        val chrome: FirmwareChrome,
    ) {
        fun allFiles(): Set<File> = stored.values.map { it.file }.toSet() + allFallbackFiles + chromeFiles.values
    }

    private companion object {
        const val SUFFIX = ".font"
        const val PART = ".part"
        const val FALLBACK_PREFIX = "fallback-"
        const val CHROME_PREFIX = "chrome-"
        const val CHROME_SUFFIX = ".png"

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

/** Formats the user-visible verification status after a successful Zune HD firmware asset import. */
internal fun formatFirmwareImportSuccess(result: ZuneFirmwareFonts.Result.Ready): String {
    val parts = buildList {
        add("${result.fonts.size} fonts")
        if (result.fallbackFonts.isNotEmpty()) add("${result.fallbackFonts.size} cjk fallbacks")
        if (result.chrome.isNotEmpty()) add("${result.chrome.size} glow textures")
    }
    val summary = when (parts.size) {
        1 -> parts[0]
        2 -> "${parts[0]} and ${parts[1]}"
        else -> "${parts.dropLast(1).joinToString(", ")} and ${parts.last()}"
    }
    val short = result.firmwareSha256.take(16)
    return when {
        result.matchedVersion != null && result.allFontHashesMatch ->
            "imported $summary from zune hd ${result.matchedVersion} (sha-256 verified)."
        result.allFontHashesMatch ->
            "imported $summary (asset sha-256 verified; file sha-256 $short…)."
        else ->
            "imported $summary (sha-256 did not match ${ZuneFirmwareFonts.EXPECTED_VERSION}; file sha-256 $short…)."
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

/** Pre-builds Android 10+ platform fallback [PlatformFontFamily] instances once per batch. */
private fun buildPlatformFallbacks(fallbacks: List<File>): List<PlatformFontFamily> {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return emptyList()
    return fallbacks.mapNotNull { fallback ->
        runCatching { PlatformFontFamily.Builder(Font.Builder(fallback).build()).build() }.getOrNull()
    }
}

private fun androidLoadWithPrebuiltFallbacks(file: File, fallbacks: List<PlatformFontFamily>): Typeface? {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && fallbacks.isNotEmpty()) {
        val chained = runCatching {
            val primaryFamily = PlatformFontFamily.Builder(Font.Builder(file).build()).build()
            val builder = Typeface.CustomFallbackBuilder(primaryFamily)
            for (fallback in fallbacks) builder.addCustomFallback(fallback)
            builder.build()
        }.getOrNull()
        if (chained != null) return chained
    }
    return runCatching { Typeface.Builder(file).build() }.getOrNull()
}

/**
 * The typeface Android makes of [file], chaining [fallbacks] behind it on Android 10+ so
 * Japanese and Korean glyphs render in the firmware's own fallback faces.
 */
private fun androidLoadWithFallbacks(file: File, fallbacks: List<File>): Typeface? =
    androidLoadWithPrebuiltFallbacks(file, buildPlatformFallbacks(fallbacks))

/** Maximum decoded width or height accepted for a firmware glow PNG (real assets are <= 104 px). */
private const val MAX_CHROME_DIMENSION = 512

/** Decodes a bounded firmware glow PNG into an [ImageBitmap], refusing oversized or unreadable images. */
private fun androidDecodeImage(file: File): ImageBitmap? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    if (bounds.outWidth !in 1..MAX_CHROME_DIMENSION || bounds.outHeight !in 1..MAX_CHROME_DIMENSION) {
        return null
    }
    BitmapFactory.decodeFile(file.path)?.asImageBitmap()
}.getOrNull()
