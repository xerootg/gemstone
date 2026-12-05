package io.github.xerootg.zunelauncher.sources.jellyfin

import io.github.xerootg.zunelauncher.media.SourceTrouble
import io.github.xerootg.zunelauncher.sources.ServerException
import io.github.xerootg.zunelauncher.sources.fetch
import io.github.xerootg.zunelauncher.sources.troubleOf
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** A failed call. Its message names the kind of trouble and the HTTP status only, never an address. */
internal class JellyfinException(trouble: SourceTrouble, aboutServer: Boolean = true, status: Int? = null) :
    ServerException(trouble, aboutServer, "jellyfin call failed: $trouble ${status ?: ""}")

/**
 * Builds and makes calls to one Jellyfin server. Every call has the shared client's timeouts and
 * is cancelled with the coroutine that made it, carries the Authorization header that says which
 * app and device is asking (and, once signed in, the token), and fails only as a
 * [JellyfinException].
 */
internal class JellyfinClient(
    private val http: OkHttpClient,
    val base: HttpUrl,
    private val info: JellyfinClientInfo,
    private val deviceId: String,
    val auth: JellyfinAuth?,
) {
    /** The address of [path] under the server's address, with [params]. Carries no sign-in. */
    fun url(path: String, params: List<Pair<String, String>> = emptyList()): HttpUrl =
        base.newBuilder().addPathSegments(path).apply { params.forEach { (k, v) -> addQueryParameter(k, v) } }.build()

    /** The header to send with requests the player makes itself. */
    fun authorization(): String = info.header(deviceId, auth?.token)

    suspend fun <T> get(path: String, params: List<Pair<String, String>>, reader: KSerializer<T>): T =
        call(Request.Builder().url(url(path, params)), reader)

    suspend fun <T> post(path: String, params: List<Pair<String, String>>, body: JsonElement?, reader: KSerializer<T>?): T? {
        val payload = (body?.toString() ?: "").toRequestBody(JSON)
        return call(Request.Builder().url(url(path, params)).post(payload), reader)
    }

    private suspend fun <T> call(builder: Request.Builder, reader: KSerializer<T>?): T {
        val request = builder.header("Authorization", authorization()).header("Accept", "application/json").build()
        return try {
            http.fetch(request) { reply ->
                when (reply.code) {
                    401, 403 -> throw JellyfinException(SourceTrouble.WrongSignIn, status = reply.code)
                    // About the one thing asked for, not the server.
                    400, 404 -> throw JellyfinException(SourceTrouble.Failed, aboutServer = false, status = reply.code)
                }
                if (!reply.isSuccessful) throw JellyfinException(SourceTrouble.Failed, status = reply.code)
                @Suppress("UNCHECKED_CAST")
                if (reader == null) return@fetch null as T
                val text = reply.body?.string() ?: throw JellyfinException(SourceTrouble.Failed)
                json.decodeFromString(reader, text)
            }
        } catch (e: JellyfinException) {
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw JellyfinException(troubleOf(e))
        }
    }

    companion object {
        private val JSON = "application/json".toMediaType()

        val json = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
            explicitNulls = false
        }
    }
}
