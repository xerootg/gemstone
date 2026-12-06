package io.github.xerootg.zunelauncher.sources.fdroid

import io.github.xerootg.zunelauncher.sources.fetch
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.SerializationException
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import kotlin.coroutines.coroutineContext

/** How far a read of the catalogue has got: the signed entry, then the index's download as a [percent], then sorting it. */
sealed interface FetchStep {
    data object Entry : FetchStep
    data class Index(val percent: Int) : FetchStep
    data object Sorting : FetchStep
}

/** A server's answer that was not the file asked for. */
class ServerRefused(val code: Int) : IOException("answered $code")

/**
 * Brings [store] up to date with the repository over https. First the small signed entry, which
 * is believed only once its signature checks out against the pinned certificate; it names the
 * current index with its SHA-256 and size. When that index is the one already kept, nothing more
 * is downloaded. Otherwise the index is downloaded into [cache] (the server compresses it on the
 * way), refused unless it matches the entry exactly, and only then read, as a stream, into a new
 * copy. An entry older than the kept copy is refused too, so an old catalogue cannot be passed
 * off as new. Whatever goes wrong, the kept copy stays, and the downloaded files are removed.
 */
class CatalogueFetcher(
    private val http: OkHttpClient,
    private val cache: File,
    private val store: CatalogueStore,
    private val parser: IndexParser,
    private val fingerprint: String = FdroidRepo.FINGERPRINT,
    private val entryAddress: String = FdroidRepo.ENTRY,
    private val address: (String) -> String = FdroidRepo::address,
) {
    /**
     * Whether a copy with [head] was made by this version of the app for this phone as it is now.
     * One that was not may lack what this version keeps of each app (the keys an update must be
     * signed with, say), so it is read anew at the next chance.
     */
    fun suits(head: CatalogueHead): Boolean = head.madeFor == parser.device.key

    /**
     * Reads the catalogue if it has changed since [kept] (the kept copy's head), or if the copy was
     * sorted for a phone other than this one is now (after a system update, say); true when a new
     * copy was put in place.
     */
    suspend fun fetch(kept: CatalogueHead?, step: (FetchStep) -> Unit): Boolean {
        cache.mkdirs()
        val jar = File(cache, "entry.jar")
        val index = File(cache, "index.json")
        try {
            step(FetchStep.Entry)
            download(entryAddress, jar, ENTRY_LIMIT.toLong())
            val entry = try {
                catalogueJson.decodeFromString(IndexEntry.serializer(), signedFile(jar, FdroidRepo.ENTRY_FILE, fingerprint).toString(Charsets.UTF_8))
            } catch (e: SerializationException) {
                throw CatalogueRefused("the signed entry cannot be read")
            } catch (e: IllegalArgumentException) {
                throw CatalogueRefused("the signed entry cannot be read")
            }
            if (kept != null && entry.timestamp < kept.timestamp) throw CatalogueRefused("the catalogue offered is older than the one kept")
            if (kept != null && entry.timestamp == kept.timestamp && suits(kept)) return false
            val file = entry.index
            if (!file.name.startsWith("/") || ".." in file.name || file.size !in 1..INDEX_LIMIT) throw CatalogueRefused("the signed entry names no usable index")
            val sha256 = download(address(file.name), index, file.size) { got -> step(FetchStep.Index((got * 100 / file.size).toInt())) }
            if (!sha256.equals(file.sha256, ignoreCase = true) || index.length() != file.size) throw CatalogueRefused("the index does not match its signed entry")
            coroutineContext.ensureActive()
            step(FetchStep.Sorting)
            val copy = store.begin()
            try {
                val head = index.bufferedReader().use { reader ->
                    parser.parse(reader) { app -> copy.app(app) }
                }
                coroutineContext.ensureActive()
                // The signed entry's time is what the next check compares with.
                copy.commit(head.copy(timestamp = entry.timestamp, madeFor = parser.device.key))
            } catch (e: Exception) {
                copy.abandon()
                throw e
            }
            return true
        } finally {
            jar.delete()
            index.delete()
        }
    }

    // Downloads [url] into [into], no more than [limit] bytes, and gives the SHA-256 of what came.
    private suspend fun download(url: String, into: File, limit: Long, progress: (Long) -> Unit = {}): String =
        http.fetch(Request.Builder().url(url).build()) { reply ->
            if (!reply.isSuccessful) throw ServerRefused(reply.code)
            val body = reply.body ?: throw IOException("no body")
            into.outputStream().use { out -> copyHashed(body.byteStream(), out, limit, progress) }
        }

    companion object {
        /** Far beyond any index there is; an entry naming more is not believed. */
        const val INDEX_LIMIT = 1L shl 30
    }
}
