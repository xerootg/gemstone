package io.github.xerootg.zunelauncher.sources.subsonic

import io.github.xerootg.zunelauncher.media.SourceTrouble
import io.github.xerootg.zunelauncher.sources.troubleOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * A failed call, as the screens will describe it. Its message names only the kind of trouble
 * and the API's error code, never an address, so it is safe to log.
 */
internal class SubsonicException(val trouble: SourceTrouble, val code: Int? = null) : Exception("subsonic call failed: $trouble ${code ?: ""}")

/**
 * Builds and makes calls to one server's API. Every call runs on the IO dispatcher with the
 * shared client's timeouts, and every way it can fail comes out as a [SubsonicException].
 */
internal class SubsonicClient(private val http: OkHttpClient, val base: HttpUrl, val auth: SubsonicAuth?) {
    /** The address of [endpoint] with [params]; [signed] adds the sign-in, which only the extension list may go without. */
    fun url(endpoint: String, params: List<Pair<String, String>> = emptyList(), signed: Boolean = true): HttpUrl {
        val builder = base.newBuilder().addPathSegment("rest").addPathSegment("$endpoint.view")
        if (signed) auth?.params()?.forEach { (key, value) -> builder.addQueryParameter(key, value) }
        builder.addQueryParameter("v", API_VERSION)
        builder.addQueryParameter("c", CLIENT)
        builder.addQueryParameter("f", "json")
        params.forEach { (key, value) -> builder.addQueryParameter(key, value) }
        return builder.build()
    }

    suspend fun get(endpoint: String, params: List<Pair<String, String>> = emptyList(), signed: Boolean = true): Response =
        withContext(Dispatchers.IO) {
            val request = Request.Builder().url(url(endpoint, params, signed)).build()
            try {
                http.newCall(request).execute().use { reply ->
                    // Some servers, or a proxy in front of them, answer a bad sign-in with HTTP itself.
                    if (reply.code == 401 || reply.code == 403) throw SubsonicException(SourceTrouble.WrongSignIn)
                    if (!reply.isSuccessful) throw SubsonicException(SourceTrouble.Failed)
                    val text = reply.body?.string() ?: throw SubsonicException(SourceTrouble.Failed)
                    val response = json.decodeFromString(Envelope.serializer(), text).response
                    if (response.status != "ok") {
                        val code = response.error?.code
                        throw SubsonicException(troubleForCode(code), code)
                    }
                    response
                }
            } catch (e: SubsonicException) {
                throw e
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                throw SubsonicException(troubleOf(e))
            }
        }

    companion object {
        /** The version of the Subsonic API this app was written against. */
        const val API_VERSION = "1.16.1"
        const val CLIENT = "zune-launcher"

        // Older servers send numeric ids without quotes; lenient reading takes them as text.
        val json = Json {
            ignoreUnknownKeys = true
            isLenient = true
            coerceInputValues = true
            explicitNulls = false
        }

        /** The API's error codes: 40 wrong credentials, 41 and 42 refused method, 44 bad key, 50 not allowed. */
        fun troubleForCode(code: Int?): SourceTrouble = when (code) {
            40, 41, 42, 43, 44, 50 -> SourceTrouble.WrongSignIn
            else -> SourceTrouble.Failed
        }
    }
}
