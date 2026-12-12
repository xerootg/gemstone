package io.github.xerootg.gemstone.sources.youtube

import io.github.xerootg.gemstone.sources.fetch
import io.github.xerootg.gemstone.sources.followsNoRedirects
import io.github.xerootg.gemstone.sources.ytmusic.YtMusicParser
import io.github.xerootg.gemstone.sources.ytmusic.YtSession
import io.github.xerootg.gemstone.sources.ytmusic.YtSessionHolder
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

/**
 * Why a YouTube web interface call went wrong. Messages name only the kind of trouble, never
 * what was searched or browsed, and never anything of a session.
 */
internal class YouTubeException(val kind: Kind, message: String) : Exception(message) {
    enum class Kind { Unreachable, Refused, Changed, SignedOut }
}

private class SessionRejected : Exception()

/**
 * Calls YouTube's web client interface (`www.youtube.com/youtubei/v1/`) for subscriptions,
 * recommendations, playlists, playlist videos, channels, channel uploads and video search.
 *
 * Signed calls (`FEsubscriptions`, `FEwhat_to_watch`, `FEplaylist_aggregation`, `VL<id>`,
 * `FEchannels` and their continuations) carry the shared session from [holder] only to hosts
 * [signs] allows (YouTube's own host over https) on a client that follows no redirects. A 401 or
 * a logged-out answer drops the session once via [YtSessionHolder.rejected] and throws
 * [YouTubeException.Kind.SignedOut]. Anonymous calls (search, channel uploads) never carry cookies.
 *
 * The last few answers are kept in memory for a few minutes (keyed by session generation for
 * signed calls); [forget] drops them all. While [enabled] is false, every call fails at once
 * without touching the network. Nothing about what was browsed or searched is logged.
 */
internal class YouTubeClient(
    private val http: OkHttpClient,
    private val base: HttpUrl = YouTubeInterface.BASE,
    private val locale: Locale = Locale.getDefault(),
    private val enabled: () -> Boolean = { true },
    private val holder: YtSessionHolder? = null,
    private val signs: (HttpUrl) -> Boolean = YouTubeInterface::signable,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private class Kept(val at: Long, val answer: JsonObject)

    private val kept = object : LinkedHashMap<String, Kept>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Kept>) = size > KEPT
    }

    private val asking = Array(LOCKS) { Mutex() }

    // Signed calls never follow a redirect: one to another host would carry the session with it.
    private val signedHttp: OkHttpClient by lazy { http.followsNoRedirects() }

    suspend fun <T> subscriptions(token: String? = null, fresh: Boolean = false, read: (JsonObject) -> T): T =
        reading(YouTubeInterface.BROWSE, signed = true, fresh = fresh, read = read) {
            if (token != null) put("continuation", token) else put("browseId", YouTubeInterface.SUBSCRIPTIONS)
        }

    suspend fun <T> recommended(token: String? = null, fresh: Boolean = false, read: (JsonObject) -> T): T =
        reading(YouTubeInterface.BROWSE, signed = true, fresh = fresh, read = read) {
            if (token != null) put("continuation", token) else put("browseId", YouTubeInterface.RECOMMENDED)
        }

    suspend fun <T> playlists(token: String? = null, fresh: Boolean = false, read: (JsonObject) -> T): T =
        reading(YouTubeInterface.BROWSE, signed = true, fresh = fresh, read = read) {
            if (token != null) put("continuation", token) else put("browseId", YouTubeInterface.PLAYLISTS)
        }

    suspend fun <T> playlistVideos(playlistId: String, token: String? = null, fresh: Boolean = false, read: (JsonObject) -> T): T {
        val browseId = YouTubeInterface.playlistBrowseId(playlistId)
            ?: throw YouTubeException(YouTubeException.Kind.Changed, "invalid playlist id")
        return reading(YouTubeInterface.BROWSE, signed = true, fresh = fresh, read = read) {
            if (token != null) put("continuation", token) else put("browseId", browseId)
        }
    }

    suspend fun <T> channels(token: String? = null, fresh: Boolean = false, read: (JsonObject) -> T): T =
        reading(YouTubeInterface.BROWSE, signed = true, fresh = fresh, read = read) {
            if (token != null) put("continuation", token) else put("browseId", YouTubeInterface.CHANNELS)
        }

    suspend fun <T> channelVideos(channelId: String, token: String? = null, fresh: Boolean = false, read: (JsonObject) -> T): T =
        reading(YouTubeInterface.BROWSE, signed = false, fresh = fresh, read = read) {
            if (token != null) {
                put("continuation", token)
            } else {
                put("browseId", channelId)
                put("params", YouTubeInterface.CHANNEL_VIDEOS_PARAMS)
            }
        }

    suspend fun <T> search(query: String, token: String? = null, fresh: Boolean = false, read: (JsonObject) -> T): T =
        reading(YouTubeInterface.SEARCH, signed = false, fresh = fresh, read = read) {
            if (token != null) {
                put("continuation", token)
            } else {
                put("query", query)
                put("params", YouTubeInterface.SEARCH_VIDEOS_PARAMS)
            }
        }

    /** Drops every cached response (sign-in/sign-out or switched off). */
    fun forget() = synchronized(kept) { kept.clear() }

    private suspend fun <T> reading(
        endpoint: String,
        signed: Boolean,
        fresh: Boolean,
        read: (JsonObject) -> T,
        fields: JsonObjectBuilder.() -> Unit,
    ): T {
        if (!enabled()) throw YouTubeException(YouTubeException.Kind.Unreachable, "switched off")
        val (url, body) = request(endpoint, fields)
        val generation = if (signed) holder?.generation else null
        val key = keyOf(url, body, generation)
        val answer = if (fresh) {
            ask(url, body, signed).also { freshAnswer ->
                synchronized(kept) {
                    if (enabled() && (!signed || generation == holder?.generation)) kept[key] = Kept(clock(), freshAnswer)
                }
            }
        } else {
            cached(url, body, signed, key, generation)
        }
        return try {
            read(answer)
        } catch (e: YouTubeException) {
            // An unparseable answer is evicted so retrying asks YouTube again instead of re-reading it.
            synchronized(kept) { kept.remove(key) }
            throw e
        }
    }

    private fun request(endpoint: String, fields: JsonObjectBuilder.() -> Unit): Pair<HttpUrl, String> {
        val body = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", YouTubeInterface.CLIENT_NAME)
                    put("clientVersion", YouTubeInterface.CLIENT_VERSION)
                    put("hl", YouTubeInterface.LANGUAGE)
                    if (locale.country.isNotEmpty()) put("gl", locale.country)
                }
            }
            fields()
        }.toString()
        val url = base.newBuilder()
            .addPathSegments(endpoint)
            .addQueryParameter(YouTubeInterface.PARAM_PRETTY_PRINT, "false")
            .build()
        return url to body
    }

    private fun keyOf(url: HttpUrl, body: String, generation: Int?) =
        if (generation == null) "$url\n$body" else "$url\n$body\n#$generation"

    private suspend fun cached(url: HttpUrl, body: String, signed: Boolean, key: String, generation: Int?): JsonObject {
        return asking[Math.floorMod(key.hashCode(), LOCKS)].withLock {
            synchronized(kept) {
                if (!enabled()) throw YouTubeException(YouTubeException.Kind.Unreachable, "switched off")
                kept[key]?.takeIf { clock() - it.at < KEEP_MS }?.answer
            } ?: ask(url, body, signed).also { answer ->
                synchronized(kept) {
                    if (enabled() && (!signed || generation == holder?.generation)) kept[key] = Kept(clock(), answer)
                }
            }
        }
    }

    private suspend fun ask(url: HttpUrl, body: String, signed: Boolean): JsonObject {
        if (!enabled()) throw YouTubeException(YouTubeException.Kind.Unreachable, "switched off")
        if (!signed) return send(url, body, null)
        val sessionHolder = holder?.takeIf { signs(url) }
            ?: throw YouTubeException(YouTubeException.Kind.SignedOut, "not signed in")
        val session = sessionHolder.session()
            ?: throw YouTubeException(YouTubeException.Kind.SignedOut, "not signed in")
        return try {
            send(url, body, session)
        } catch (e: SessionRejected) {
            sessionHolder.rejected(session)
            throw YouTubeException(YouTubeException.Kind.SignedOut, "the service signed the session out")
        }
    }

    private suspend fun send(url: HttpUrl, body: String, session: YtSession?): JsonObject {
        if (!enabled()) throw YouTubeException(YouTubeException.Kind.Unreachable, "switched off")
        val request = Request.Builder().url(url)
            .header("User-Agent", YouTubeInterface.USER_AGENT)
            .header(YouTubeInterface.HEADER_CLIENT_NAME, YouTubeInterface.CLIENT_ID)
            .header(YouTubeInterface.HEADER_CLIENT_VERSION, YouTubeInterface.CLIENT_VERSION)
            .header("Origin", YouTubeInterface.ORIGIN)
            .header(YouTubeInterface.HEADER_ORIGIN, YouTubeInterface.ORIGIN)
            .header("Referer", YouTubeInterface.REFERER)
            .apply {
                if (session != null) {
                    header("Cookie", session.cookieHeader)
                    header(YouTubeInterface.HEADER_AUTHORIZATION, session.authorization(clock() / 1000, YouTubeInterface.ORIGIN))
                }
            }
            .post(body.toRequestBody(JSON))
            .build()
        val answer = try {
            (if (session != null) signedHttp else http).fetch(request) { reply ->
                when {
                    reply.isSuccessful -> reply.body?.string() ?: throw YouTubeException(YouTubeException.Kind.Changed, "an empty answer")
                    session != null && reply.code == 401 -> throw SessionRejected()
                    reply.code == 400 -> throw YouTubeException(YouTubeException.Kind.Changed, "the request was not understood")
                    else -> throw YouTubeException(YouTubeException.Kind.Refused, "the service answered ${reply.code}")
                }
            }
        } catch (e: IOException) {
            throw YouTubeException(YouTubeException.Kind.Unreachable, "no answer: ${e.javaClass.simpleName}")
        }
        val parsed = try {
            json.parseToJsonElement(answer).jsonObject
        } catch (e: SerializationException) {
            throw YouTubeException(YouTubeException.Kind.Changed, "the answer is not JSON")
        } catch (e: IllegalArgumentException) {
            throw YouTubeException(YouTubeException.Kind.Changed, "the answer is not an object")
        }
        if (session != null && YtMusicParser.loggedOut(parsed)) throw SessionRejected()
        return parsed
    }

    companion object {
        private val JSON = "application/json".toMediaType()
        private val json = Json { ignoreUnknownKeys = true }
        private const val KEPT = 16
        private const val LOCKS = 8
        const val KEEP_MS = 5 * 60_000L
    }
}
