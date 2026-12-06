package io.github.xerootg.zunelauncher.pictures

import java.io.File

/**
 * Where pictures handed to another app wait to be read: one folder per picture under [dir], in
 * the app's cache, named by the picture's id, holding the file under its own name made safe. The
 * app it went to may read it a while later (a message sent once a connection comes back), so a
 * file stays for [KEEP_MS]; after that, or once more than [KEEP_COUNT] newer ones are there, it is
 * removed the next time anything is shared. The cache is also the system's to clear.
 */
class SharedFiles(private val dir: File, private val clock: () -> Long = System::currentTimeMillis) {
    /**
     * Where the picture [id] goes, named after [original] (the name it was uploaded with) and of
     * type [mime]; [retyped] when the file is a copy in another type than the original.
     */
    fun fileFor(id: String, original: String, mime: String?, retyped: Boolean = false): File =
        File(File(dir, folderName(id)), safeName(original, mime, retyped))

    /** Removes what has waited long enough, as the rule above says; [keep] is a file just made, which stays. */
    fun cleanUp(keep: File? = null) {
        val folders = dir.listFiles { file -> file.isDirectory }?.sortedByDescending { it.lastModified() } ?: return
        val now = clock()
        folders.forEachIndexed { index, folder ->
            if (keep != null && keep.parentFile == folder) return@forEachIndexed
            if (index >= KEEP_COUNT || now - folder.lastModified() > KEEP_MS) folder.deleteRecursively()
        }
    }

    companion object {
        const val KEEP_MS = 24 * 60 * 60 * 1000L
        const val KEEP_COUNT = 10
        private const val LONGEST = 96

        // Letters, digits, dot, dash and underscore; anything else becomes an underscore.
        private val UNSAFE = Regex("[^A-Za-z0-9._-]")

        /** A folder name from an id, which is checked to be one before it gets here; anything odd in it is made safe too. */
        fun folderName(id: String): String = UNSAFE.replace(id, "_").take(LONGEST).ifEmpty { "picture" }

        /**
         * [original] as a file name that cannot leave its folder or upset the app receiving it:
         * only its last path part, safe characters, not starting with a dot, at most [LONGEST]
         * long with its extension kept, and given one from [mime] when it has none. A [retyped]
         * copy (a raw picture shared as a JPEG) drops the original's extension for its own type's.
         */
        fun safeName(original: String, mime: String?, retyped: Boolean = false): String {
            val last = original.substringAfterLast('/').substringAfterLast('\\')
            val clean = UNSAFE.replace(last, "_").trimStart('.', '_').ifEmpty { "picture" }
            val dot = clean.lastIndexOf('.')
            val extension = if (dot > 0 && !retyped) clean.substring(dot + 1).take(8) else extensionOf(mime)
            val stem = (if (dot > 0) clean.substring(0, dot) else clean).take(LONGEST - extension.length - 1).ifEmpty { "picture" }
            return if (extension.isEmpty()) stem else "$stem.$extension"
        }

        private fun extensionOf(mime: String?): String = when (mime?.lowercase()) {
            "image/jpeg" -> "jpg"
            "image/png" -> "png"
            "image/heic" -> "heic"
            "image/heif" -> "heif"
            "image/webp" -> "webp"
            "image/gif" -> "gif"
            "image/avif" -> "avif"
            else -> ""
        }
    }
}
