package io.github.xerootg.zunelauncher.pictures

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.FileProvider
import io.github.xerootg.zunelauncher.sources.ServerException
import io.github.xerootg.zunelauncher.sources.immich.ImmichSource
import io.github.xerootg.zunelauncher.sources.troubleLine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * Hands a picture to Android's share sheet, so the owner can pick any app to receive it. The
 * original (or, for a raw or other unusual type, the server's full-size copy) is downloaded into
 * the app's cache ([SharedFiles]) and offered at a content address of the app's own file
 * provider, readable only by the app the owner picks (and the share sheet, which shows it while
 * choosing); nothing is sent anywhere until a target is picked, and then by that app. Only the kind of a failure is logged, never a name or an address.
 */
class PictureShare(context: Context) {
    private val files = SharedFiles(File(context.cacheDir, FOLDER))
    private val authority = context.packageName + AUTHORITY_SUFFIX

    /** Removes shared pictures that have waited long enough; see [SharedFiles]. Reads the disk. */
    fun cleanUp() = files.cleanUp()

    /**
     * Downloads picture [id] from [source] and opens the share sheet over [from]; null once the
     * sheet is up, otherwise the one line that says why not.
     */
    suspend fun share(from: Context, source: ImmichSource, id: String): String? {
        val kept = try {
            withContext(Dispatchers.IO) { download(source, id) }
        } catch (e: ServerException) {
            return troubleLine(e.trouble)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Anything else is this side failing to keep the file: a line, never a crash.
            Log.w(TAG, "cannot keep the picture to share: ${e.javaClass.simpleName}")
            return CANNOT_KEEP
        }
        val (file, mime) = when (kept) {
            is Kept.Done -> kept.file to kept.mime
            Kept.TooLarge -> return TOO_LARGE
            Kept.NotKept -> return CANNOT_KEEP
        }
        // The provider refuses a file outside its folders; a line, not a crash.
        val uri = try {
            FileProvider.getUriForFile(from, authority, file)
        } catch (e: IllegalArgumentException) {
            return CANNOT_KEEP
        }
        val send = Intent(Intent.ACTION_SEND)
            .setType(mime)
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return try {
            from.startActivity(Intent.createChooser(send, null))
            null
        } catch (e: ActivityNotFoundException) {
            NO_SHEET
        }
    }

    /** How keeping the file went; the network failing comes out as a [ServerException] instead. */
    private sealed interface Kept {
        class Done(val file: File, val mime: String) : Kept
        data object TooLarge : Kept
        data object NotKept : Kept
    }

    // The file into its folder, written beside itself first so a half-read file is never
    // offered. Reading from the network may fail as any call does; writing here is told apart.
    private suspend fun download(source: ImmichSource, id: String): Kept {
        val asset = source.asset(id)
        val asUploaded = ImmichSource.sharesAsUploaded(asset.originalMimeType)
        return source.shareFile(id, asUploaded) { reply ->
            val body = reply.body ?: return@shareFile Kept.NotKept
            if (body.contentLength() > MOST_BYTES) return@shareFile Kept.TooLarge
            val sent = body.contentType()?.let { "${it.type}/${it.subtype}" }
            val mime = (if (asUploaded) asset.originalMimeType else sent) ?: sent ?: DEFAULT_MIME
            // The copy keeps the picture's name but takes the extension of its own type.
            val name = if (asUploaded) asset.originalFileName else asset.originalFileName.substringBeforeLast('.')
            val file = files.fileFor(id, name, mime)
            // Its own name for each download, so two shares of one picture never write one file.
            val partial = File(file.parentFile, "${file.name}.${System.nanoTime()}$PARTIAL")
            val out = try {
                files.cleanUp(keep = file)
                file.parentFile?.mkdirs()
                partial.outputStream()
            } catch (e: IOException) {
                Log.w(TAG, "cannot keep the picture to share: ${e.javaClass.simpleName}")
                return@shareFile Kept.NotKept
            }
            var outcome: Kept = Kept.NotKept
            try {
                out.use {
                    val input = body.byteStream()
                    val buffer = ByteArray(BUFFER)
                    var total = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > MOST_BYTES) return@shareFile Kept.TooLarge
                        try {
                            out.write(buffer, 0, read)
                        } catch (e: IOException) {
                            Log.w(TAG, "cannot keep the picture to share: ${e.javaClass.simpleName}")
                            return@shareFile Kept.NotKept
                        }
                    }
                }
                if (partial.renameTo(file)) outcome = Kept.Done(file, mime)
            } finally {
                partial.delete()
            }
            outcome
        }
    }

    private companion object {
        const val TAG = "PictureShare"
        const val FOLDER = "shared"
        const val AUTHORITY_SUFFIX = ".pictures"
        const val PARTIAL = ".part"
        const val DEFAULT_MIME = "image/*"
        const val BUFFER = 64 * 1024
        const val MOST_BYTES = 256L shl 20
        const val TOO_LARGE = "this picture is too large to share from here"
        const val CANNOT_KEEP = "could not keep the picture on this phone to share it: try again"
        const val NO_SHEET = "this phone has no share sheet to hand the picture to"
    }
}
