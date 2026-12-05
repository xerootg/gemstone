package io.github.xerootg.zunelauncher.sources.ytmusic

import io.github.xerootg.zunelauncher.sources.fetch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Why a call to the interface went wrong. [Kind.Changed] is an answer that no longer looks like
 * what this client reads, or a request the interface no longer takes: the client needs an update,
 * and asking again will not help. Messages name only the kind of trouble, never what was asked.
 */
internal class YtMusicException(val kind: Kind, message: String) : Exception(message) {
    enum class Kind { Unreachable, Refused, Changed }
}

/**
 * Calls the interface anonymously: no account, no cookies, and no identifier but the country the
 * phone is set to, which picks the charts; answers are always asked for in English. The last few answers are kept
 * in memory for a few minutes, and two asks for the same thing at once share one call, so the rows
 * of one page asking for the same thing ask the service once; nothing is written anywhere, and
 * nothing about what was asked is logged.
 */
internal class YtMusicClient(
    private val http: OkHttpClient,
    private val base: HttpUrl = YtMusicInterface.BASE,
    private val locale: Locale = Locale.getDefault(),
    private val off: AtomicBoolean = AtomicBoolean(false),
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private class Kept(val at: Long, val answer: JsonObject)

    // Least used dropped first. Guarded by itself.
    private val kept = object : LinkedHashMap<String, Kept>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Kept>) = size > KEPT
    }

    // An ask holds the lock its key falls on while it calls, so a second ask for the same thing
    // waits and then finds the answer kept. A few locks shared by all keys keep asks for different
    // things mostly apart without a lock per key to clean up.
    private val asking = Array(LOCKS) { Mutex() }

    suspend fun browse(browseId: String, params: String? = null): JsonObject = call(YtMusicInterface.BROWSE) {
        put("browseId", browseId)
        if (params != null) put("params", params)
    }

    /**
     * A page, made sense of by [read]. An answer [read] turns down is not kept, so asking again
     * asks the service again rather than finding the same answer.
     */
    suspend fun <T> browse(browseId: String, read: (JsonObject) -> T): T = reading(read, YtMusicInterface.BROWSE) { put("browseId", browseId) }

    /** A search, made sense of by [read], an answer it turns down not kept, as for [browse]. */
    suspend fun <T> search(query: String, params: String, read: (JsonObject) -> T): T = reading(read, YtMusicInterface.SEARCH) {
        put("query", query)
        put("params", params)
    }

    /** The next page of a search, made sense of by [read], as for [search]. */
    suspend fun <T> searchMore(token: String, read: (JsonObject) -> T): T = reading(read, YtMusicInterface.SEARCH, token) {}

    private suspend fun <T> reading(read: (JsonObject) -> T, endpoint: String, token: String? = null, fields: JsonObjectBuilder.() -> Unit): T {
        val (url, body) = request(endpoint, token, fields)
        val answer = call(url, body)
        return try {
            read(answer)
        } catch (e: YtMusicException) {
            synchronized(kept) { kept.remove("$url\n$body") }
            throw e
        }
    }

    /** The next page of a list the interface handed a [token] for. */
    suspend fun browseMore(token: String): JsonObject = call(YtMusicInterface.BROWSE, token) {}

    suspend fun search(query: String, params: String): JsonObject = call(YtMusicInterface.SEARCH) {
        put("query", query)
        put("params", params)
    }

    suspend fun searchMore(token: String): JsonObject = call(YtMusicInterface.SEARCH, token) {}

    /** What plays next after a song, which starts with the song itself. */
    suspend fun next(videoId: String): JsonObject = call(YtMusicInterface.NEXT) {
        put("videoId", videoId)
        put("isAudioOnly", true)
    }

    private suspend fun call(endpoint: String, token: String? = null, fields: JsonObjectBuilder.() -> Unit): JsonObject {
        val (url, body) = request(endpoint, token, fields)
        return call(url, body)
    }

    // Where an ask goes and what it says.
    private fun request(endpoint: String, token: String?, fields: JsonObjectBuilder.() -> Unit): Pair<HttpUrl, String> {
        val body = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", YtMusicInterface.CLIENT_NAME)
                    put("clientVersion", YtMusicInterface.CLIENT_VERSION)
                    put("hl", YtMusicInterface.LANGUAGE)
                    if (locale.country.isNotEmpty()) put("gl", locale.country)
                }
            }
            fields()
        }.toString()
        val url = base.newBuilder().addPathSegment(endpoint)
            .addQueryParameter(YtMusicInterface.PARAM_KEY, YtMusicInterface.KEY)
            .addQueryParameter(YtMusicInterface.PARAM_PRETTY_PRINT, "false")
            .apply {
                if (token != null) {
                    for (name in YtMusicInterface.CONTINUATION_PARAMS) addQueryParameter(name, token)
                    addQueryParameter(YtMusicInterface.PARAM_TYPE, YtMusicInterface.CONTINUATION_TYPE)
                }
            }.build()
        return url to body
    }

    private suspend fun call(url: HttpUrl, body: String): JsonObject {
        val key = "$url\n$body"
        return asking[Math.floorMod(key.hashCode(), LOCKS)].withLock {
            synchronized(kept) { kept[key]?.takeIf { clock() - it.at < KEEP_MS }?.answer } ?: ask(url, body).also { answer ->
                synchronized(kept) { kept[key] = Kept(clock(), answer) }
            }
        }
    }

    private suspend fun ask(url: HttpUrl, body: String): JsonObject {
        // Switched off: the screens still holding the catalogue get nothing, as if unreachable.
        if (off.get()) throw YtMusicException(YtMusicException.Kind.Unreachable, "switched off")
        val request = Request.Builder().url(url)
            .header("User-Agent", YtMusicInterface.USER_AGENT)
            .header(YtMusicInterface.HEADER_CLIENT_NAME, YtMusicInterface.CLIENT_NAME)
            .header(YtMusicInterface.HEADER_CLIENT_VERSION, YtMusicInterface.CLIENT_VERSION)
            .header(YtMusicInterface.HEADER_ORIGIN, YtMusicInterface.ORIGIN)
            .header("Referer", YtMusicInterface.REFERER)
            .post(body.toRequestBody(JSON))
            .build()
        val answer = try {
            http.fetch(request) { reply ->
                when {
                    reply.isSuccessful -> reply.body?.string() ?: throw YtMusicException(YtMusicException.Kind.Changed, "an empty answer")
                    // The interface turns down a request it no longer understands with a 400.
                    reply.code == 400 -> throw YtMusicException(YtMusicException.Kind.Changed, "the request was not understood")
                    else -> throw YtMusicException(YtMusicException.Kind.Refused, "the service answered ${reply.code}")
                }
            }
        } catch (e: IOException) {
            throw YtMusicException(YtMusicException.Kind.Unreachable, "no answer: ${e.javaClass.simpleName}")
        }
        return try {
            json.parseToJsonElement(answer).jsonObject
        } catch (e: SerializationException) {
            throw YtMusicException(YtMusicException.Kind.Changed, "the answer is not JSON")
        } catch (e: IllegalArgumentException) {
            throw YtMusicException(YtMusicException.Kind.Changed, "the answer is not an object")
        }
    }

    companion object {
        private val JSON = "application/json".toMediaType()
        private val json = Json { ignoreUnknownKeys = true }
        // A whole parsed page is large, so only the last few are kept.
        private const val KEPT = 12
        private const val LOCKS = 8

        /** How long an answer, and what was read on from it, is used again. */
        const val KEEP_MS = 10 * 60_000L
    }
}
