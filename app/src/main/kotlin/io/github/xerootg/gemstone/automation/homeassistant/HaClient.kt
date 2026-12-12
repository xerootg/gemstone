package io.github.xerootg.gemstone.automation.homeassistant

import io.github.xerootg.gemstone.automation.ActionException
import io.github.xerootg.gemstone.automation.Deadline
import io.github.xerootg.gemstone.automation.Failure
import io.github.xerootg.gemstone.automation.failureOf
import io.github.xerootg.gemstone.automation.failureOfStatus
import io.github.xerootg.gemstone.automation.Networks
import io.github.xerootg.gemstone.sources.fetch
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
 * a bearer token, at whichever of its addresses answers (see [HaRoute]). Reads go through
 * [read]; service calls, which act on things in the home, through [send], which never retries.
 * Every call is held to a [Deadline], so nothing waits longer than that across both addresses.
 * Everything fails only as an [ActionException], whose message holds no address or token.
 *
 * Paths used: `GET /api/` (the API is running and the token works), `GET /api/config` (the
 * home's name), `GET /api/states` (every entity), `GET /api/states/<entity_id>` (one entity;
 * 404 once it is gone), and `POST /api/services/<domain>/<service>` with
 * `{"entity_id": ...}` and, for a lock that asks for one, `"code"`.
 */
internal class HaClient(
    private val read: OkHttpClient,
    private val send: OkHttpClient,
    val route: HaRoute,
    private val token: String,
) {
    /** A client for a server known by one address, tried whatever the networks: what tests use. */
    constructor(read: OkHttpClient, send: OkHttpClient, base: HttpUrl, token: String) : this(read, send, HaRoute(HaAddresses(base), Networks.Unknown), token)

    /** Proves the server is a Home Assistant API and the token works; returns the home's name, if it has one. */
    suspend fun check(deadline: Deadline = Deadline(READ_MS)): String? {
        val running = get("api/", deadline) { json.decodeFromString(ApiStatus.serializer(), it) }
        if (running.message.isBlank()) throw ActionException(Failure.Unexpected)
        return try {
            get("api/config", deadline) { json.decodeFromString(HaConfig.serializer(), it) }.locationName
        } catch (e: ActionException) {
            // The name is only a label; the server already answered as itself.
            null
        }
    }

    suspend fun states(deadline: Deadline = Deadline(READ_MS)): List<HaEntity> =
        get("api/states", deadline) { json.decodeFromString(ListSerializer(HaEntity.serializer()), it) }

    /** One entity's state; fails as [Failure.Gone] once the server no longer has it. */
    suspend fun state(entityId: String, deadline: Deadline = Deadline(READ_MS)): HaEntity =
        get("api/states/$entityId", deadline) { json.decodeFromString(HaEntity.serializer(), it) }

    /** Calls [service] of [domain] on [entityId] once, with [code] when there is one. */
    suspend fun call(domain: String, service: String, entityId: String, code: String?, deadline: Deadline = Deadline(SEND_MS)) {
        val body = buildJsonObject {
            put("entity_id", entityId)
            if (code != null) put("code", code)
        }.toString().toRequestBody(JSON)
        // The reply lists the states that changed, which are read back separately.
        route.send(send, deadline) { http, base -> make(http, true, request(base, "api/services/$domain/$service").post(body).build()) { } }
    }

    private suspend fun <T> get(path: String, deadline: Deadline, parse: (String) -> T): T = route.read(read, deadline) { http, base ->
        make(http, false, request(base, path).get().build()) { reply ->
            // Taken in first, outside the parse: a body that stalls or breaks off is a failure to
            // get an answer, which lets a read move on to the other address.
            val text = reply.body?.string().orEmpty()
            try {
                parse(text)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                // With its status: the server did answer, only not in a way that could be read.
                throw ActionException(Failure.Unexpected, reply.code)
            }
        }
    }

    private fun request(base: HttpUrl, path: String) = Request.Builder()
        .url(base.newBuilder().addPathSegments(path).build())
        .header("Authorization", "Bearer $token")
        .header("Accept", "application/json")

    private suspend fun <T> make(http: OkHttpClient, sent: Boolean, request: Request, read: (Response) -> T): T = try {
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
        throw ActionException(failureOf(e, sent = sent))
    }

    override fun toString() = "HaClient"

    companion object {
        private val JSON = "application/json".toMediaType()

        /** How long a read may take, both addresses together. */
        const val READ_MS = 7500L

        /** How long an action may take, the read before it and both addresses together. */
        const val SEND_MS = 7500L

        val json = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
            explicitNulls = false
        }
    }
}
