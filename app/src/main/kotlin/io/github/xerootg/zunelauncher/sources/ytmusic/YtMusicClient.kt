package io.github.xerootg.zunelauncher.sources.ytmusic

import io.github.xerootg.zunelauncher.sources.fetch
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

/**
 * Why a call to the interface went wrong. [Kind.Changed] is an answer that no longer looks like
 * what this client reads, or a request the interface no longer takes: the client needs an update,
 * and asking again will not help. Messages name only the kind of trouble, never what was asked.
 */
internal class YtMusicException(val kind: Kind, message: String) : Exception(message) {
    enum class Kind { Unreachable, Refused, Changed }
}

/**
 * Calls the interface anonymously: no account, no cookies, and no identifier but the language and
 * country the phone is set to, which pick the charts and the words. Each answer is kept in memory
 * for a few minutes, so the rows of one page asking for the same thing ask the service once;
 * nothing is written anywhere, and nothing about what was asked is logged.
 */
internal class YtMusicClient(
    private val http: OkHttpClient,
    private val base: HttpUrl = YtMusicInterface.BASE,
    private val locale: Locale = Locale.getDefault(),
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private class Kept(val at: Long, val answer: JsonObject)

    // Least used dropped first. Guarded by itself.
    private val kept = object : LinkedHashMap<String, Kept>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Kept>) = size > KEPT
    }

    suspend fun browse(browseId: String, params: String? = null): JsonObject = call("browse") {
        put("browseId", browseId)
        if (params != null) put("params", params)
    }

    /** The next page of a list the interface handed a [token] for. */
    suspend fun browseMore(token: String): JsonObject = call("browse", token) {}

    suspend fun search(query: String, params: String): JsonObject = call("search") {
        put("query", query)
        put("params", params)
    }

    suspend fun searchMore(token: String): JsonObject = call("search", token) {}

    /** What plays next after a song, which starts with the song itself. */
    suspend fun next(videoId: String): JsonObject = call("next") {
        put("videoId", videoId)
        put("isAudioOnly", true)
    }

    private suspend fun call(endpoint: String, token: String? = null, fields: JsonObjectBuilder.() -> Unit): JsonObject {
        val body = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", YtMusicInterface.CLIENT_NAME)
                    put("clientVersion", YtMusicInterface.CLIENT_VERSION)
                    put("hl", locale.language.ifEmpty { "en" })
                    if (locale.country.isNotEmpty()) put("gl", locale.country)
                }
            }
            fields()
        }.toString()
        val url = base.newBuilder().addPathSegment(endpoint)
            .addQueryParameter("key", YtMusicInterface.KEY)
            .addQueryParameter("prettyPrint", "false")
            .apply {
                if (token != null) {
                    addQueryParameter("ctoken", token)
                    addQueryParameter("continuation", token)
                    addQueryParameter("type", "next")
                }
            }.build()
        val key = "$url\n$body"
        synchronized(kept) { kept[key]?.takeIf { clock() - it.at < KEEP_MS }?.let { return it.answer } }
        val request = Request.Builder().url(url)
            .header("User-Agent", YtMusicInterface.USER_AGENT)
            .header("X-YouTube-Client-Name", YtMusicInterface.CLIENT_NAME)
            .header("X-YouTube-Client-Version", YtMusicInterface.CLIENT_VERSION)
            .header("X-Origin", YtMusicInterface.ORIGIN)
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
        val parsed = try {
            json.parseToJsonElement(answer).jsonObject
        } catch (e: SerializationException) {
            throw YtMusicException(YtMusicException.Kind.Changed, "the answer is not JSON")
        } catch (e: IllegalArgumentException) {
            throw YtMusicException(YtMusicException.Kind.Changed, "the answer is not an object")
        }
        synchronized(kept) { kept[key] = Kept(clock(), parsed) }
        return parsed
    }

    private companion object {
        val JSON = "application/json".toMediaType()
        val json = Json { ignoreUnknownKeys = true }
        const val KEPT = 48
        const val KEEP_MS = 10 * 60_000L
    }
}
