package io.github.xerootg.zunelauncher.automation.homeassistant

import io.github.xerootg.zunelauncher.automation.ActionException
import io.github.xerootg.zunelauncher.automation.Failure
import io.github.xerootg.zunelauncher.automation.failureOf
import io.github.xerootg.zunelauncher.automation.failureOfStatus
import io.github.xerootg.zunelauncher.sources.fetch
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

/**
 * Calls to one Home Assistant server over its REST API, with a long-lived access token sent as
 * a bearer token. Reads go through [read]; service calls, which act on things in the home,
 * through [send], which never retries. Everything fails only as an [ActionException], whose
 * message holds no address or token.
 *
 * Paths used: `GET /api/` (the API is running and the token works), `GET /api/config` (the
 * home's name), `GET /api/states` (every entity), `GET /api/states/<entity_id>` (one entity;
 * 404 once it is gone), and `POST /api/services/<domain>/<service>` with
 * `{"entity_id": ...}` and, for a lock that asks for one, `"code"`.
 */
internal class HaClient(
    private val read: OkHttpClient,
    private val send: OkHttpClient,
    val base: HttpUrl,
    private val token: String,
) {
    /** Proves the address is a Home Assistant API and the token works; returns the home's name, if it has one. */
    suspend fun check(): String? {
        val running = get("api/") { json.decodeFromString(ApiStatus.serializer(), it) }
        if (running.message.isBlank()) throw ActionException(Failure.Unexpected)
        return try {
            get("api/config") { json.decodeFromString(HaConfig.serializer(), it) }.locationName
        } catch (e: ActionException) {
            // The name is only a label; the server already answered as itself.
            null
        }
    }

    suspend fun states(): List<HaEntity> = get("api/states") { json.decodeFromString(ListSerializer(HaEntity.serializer()), it) }

    /** One entity's state; fails as [Failure.Gone] once the server no longer has it. */
    suspend fun state(entityId: String): HaEntity = get("api/states/$entityId") { json.decodeFromString(HaEntity.serializer(), it) }

    /** Calls [service] of [domain] on [entityId] once, with [code] when there is one. */
    suspend fun call(domain: String, service: String, entityId: String, code: String?) {
        val body = buildJsonObject {
            put("entity_id", entityId)
            if (code != null) put("code", code)
        }.toString().toRequestBody(JSON)
        // The reply lists the states that changed, which are read back separately.
        make(send, request("api/services/$domain/$service").post(body).build()) { }
    }

    private suspend fun <T> get(path: String, parse: (String) -> T): T = make(read, request(path).get().build()) { reply ->
        try {
            parse(reply.body?.string().orEmpty())
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            throw ActionException(Failure.Unexpected)
        }
    }

    private fun request(path: String) = Request.Builder()
        .url(base.newBuilder().addPathSegments(path).build())
        .header("Authorization", "Bearer $token")
        .header("Accept", "application/json")

    private suspend fun <T> make(http: OkHttpClient, request: Request, read: (Response) -> T): T = try {
        http.fetch(request) { reply ->
            if (!reply.isSuccessful) throw ActionException(failureOfStatus(reply.code), reply.code)
            read(reply)
        }
    } catch (e: ActionException) {
        throw e
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // A service call may have arrived once it was on its way; a read is only a read.
        throw ActionException(failureOf(e, sent = http === send))
    }

    override fun toString() = "HaClient"

    companion object {
        private val JSON = "application/json".toMediaType()

        val json = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
            explicitNulls = false
        }
    }
}
