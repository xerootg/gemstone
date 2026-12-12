package io.github.xerootg.gemstone.automation.homeassistant

import io.github.xerootg.gemstone.automation.ActionException
import io.github.xerootg.gemstone.automation.ActionTime
import io.github.xerootg.gemstone.automation.Deadline
import io.github.xerootg.gemstone.automation.Failure
import io.github.xerootg.gemstone.automation.failureOf
import io.github.xerootg.gemstone.automation.failureOfStatus
import io.github.xerootg.gemstone.automation.Networks
import io.github.xerootg.gemstone.sources.fetch
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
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
 * a bearer token, at whichever of its addresses Home Assistant answers at (see [HaRouter]). Reads
 * go through [read] and count only once their answer is surely Home Assistant's: the shape asked
 * for, or Home Assistant's own refusal. Service calls, which act on things in the home, go
 * through [send], once, to an address [reach] found, and are never retried. Every call is held
 * to a [Deadline], so nothing waits longer than that across both addresses. Everything fails
 * only as an [ActionException], whose message holds no address or token.
 *
 * Paths used: `GET /api/` (the API is running and the token works; also the check before an
 * action), `GET /api/config` (the home's name), `GET /api/states` (every entity),
 * `GET /api/states/<entity_id>` (one entity; 404 with Home Assistant's own "entity not found"
 * once it is gone), and `POST /api/services/<domain>/<service>` with `{"entity_id": ...}` and,
 * for a lock that asks for one, `"code"`.
 */
internal class HaClient(
    private val read: OkHttpClient,
    private val send: OkHttpClient,
    val route: HaRouter,
    private val token: String,
) {
    /** A client for a server known by one address, tried whatever the networks: what tests use. */
    constructor(read: OkHttpClient, send: OkHttpClient, base: HttpUrl, token: String, time: ActionTime = ActionTime.System) :
        this(read, send, HaRouter(HaAddresses(base), Networks.Unknown, time), token)

    /** The clock this server's limits run on. */
    val time: ActionTime get() = route.time

    /** Proves the server is a Home Assistant API and the token works; returns the home's name, if it has one. */
    suspend fun check(deadline: Deadline = Deadline(READ_MS, time)): String? {
        get("api/", deadline, parse = ::running)
        return try {
            // Only a body that names the home is Home Assistant's: any other object (a proxy's
            // error in JSON, say) must not win over the address that really answers.
            get("api/config", deadline) { json.decodeFromString(HaConfig.serializer(), it).takeIf { config -> config.locationName != null } }?.locationName
        } catch (e: ActionException) {
            // The name is only a label; the server already answered as itself.
            null
        }
    }

    suspend fun states(deadline: Deadline = Deadline(READ_MS, time)): List<HaEntity> =
        get("api/states", deadline) { text ->
            // Home Assistant gives every entity a state, if only an empty one: a list with an
            // entity without one is someone else's.
            val elements = json.parseToJsonElement(text) as? JsonArray ?: return@get null
            if (!elements.all(::hasState)) return@get null
            json.decodeFromJsonElement(ListSerializer(HaEntity.serializer()), elements)
        }

    /** One entity's state; fails as [Failure.Gone] only once Home Assistant itself says it no longer has it. */
    suspend fun state(entityId: String, deadline: Deadline = Deadline(READ_MS, time)): HaEntity =
        get("api/states/$entityId", deadline, refusal = ::entityGone) { text ->
            val element = json.parseToJsonElement(text)
            if (!hasState(element)) return@get null
            json.decodeFromJsonElement(HaEntity.serializer(), element).takeIf { it.entityId == entityId }
        }

    /**
     * Finds the address an action goes to: `GET /api/` with the token at every address at once,
     * the first that answers as Home Assistant winning. Fails when none does.
     */
    suspend fun reach(deadline: Deadline): Reached = route.reach(read, deadline) { http, base ->
        fetchChecked(http, base, "api/", ::running).let { reply -> if (reply is HaReply.Refusal) reply else HaReply.Answer(Unit) }
    }

    /** Calls [service] of [domain] on [entityId] once, with [code] when there is one, at the address [to]. */
    suspend fun call(to: Reached, domain: String, service: String, entityId: String, code: String?, deadline: Deadline = Deadline(SEND_MS, time)) {
        val body = buildJsonObject {
            put("entity_id", entityId)
            if (code != null) put("code", code)
        }.toString().toRequestBody(JSON)
        // The reply lists the states that changed, which are read back separately.
        route.sendTo(to, send, deadline) { http, base ->
            make(http, true, request(base, "api/services/$domain/$service").post(body).build()) { reply ->
                if (!reply.isSuccessful) throw ActionException(failureOfStatus(reply.code), reply.code)
            }
        }
    }

    private suspend fun <T> get(
        path: String,
        deadline: Deadline,
        refusal: (Int, String) -> ActionException? = { _, _ -> null },
        parse: (String) -> T?,
    ): T = route.read(read, deadline) { http, base -> fetchChecked(http, base, path, parse, refusal) }

    /**
     * Makes one read at one address and says whether Home Assistant answered: [parse] gives the
     * value, or null (or throws) when the body is not the answer asked for; [refusal] turns an
     * error that only Home Assistant sends into its refusal. Anything else fails, as not Home
     * Assistant's answer.
     */
    private suspend fun <T> fetchChecked(
        http: OkHttpClient,
        base: HttpUrl,
        path: String,
        parse: (String) -> T?,
        refusal: (Int, String) -> ActionException? = { _, _ -> null },
    ): HaReply<T> = make(http, false, request(base, path).get().build()) { reply ->
        // Taken in first, outside the parse: a body that stalls or breaks off is a failure to
        // get an answer, not an answer.
        val text = reply.body?.string().orEmpty()
        if (!reply.isSuccessful) {
            refusal(reply.code, text)?.let { return@make HaReply.Refusal(it) }
            throw ActionException(failureOfStatus(reply.code), reply.code)
        }
        val value = try {
            parse(text)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            null
        }
        // With its status: something answered, only not as Home Assistant.
        HaReply.Answer(value ?: throw ActionException(Failure.Unexpected, reply.code))
    }

    private fun request(base: HttpUrl, path: String) = Request.Builder()
        .url(base.newBuilder().addPathSegments(path).build())
        .header("Authorization", "Bearer $token")
        .header("Accept", "application/json")

    private suspend fun <T> make(http: OkHttpClient, sent: Boolean, request: Request, read: (Response) -> T): T = try {
        http.fetch(request, read)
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

        /** How long an action may take: the read before it, the check of which address answers, and the call. */
        const val SEND_MS = 7500L

        // Home Assistant's own answer at `GET /api/` when the API runs and the token works.
        private fun running(text: String): Unit? =
            json.decodeFromString(ApiStatus.serializer(), text).message.takeIf { it.startsWith("API running") }?.let { }

        // Home Assistant's own "entity not found" for an entity it no longer has: never another device's 404.
        private fun entityGone(status: Int, text: String): ActionException? {
            if (status != 404) return null
            val message = try {
                json.decodeFromString(ApiStatus.serializer(), text).message
            } catch (e: Exception) {
                return null
            }
            return if (message == ENTITY_NOT_FOUND) ActionException(Failure.Gone, status) else null
        }

        private const val ENTITY_NOT_FOUND = "Entity not found."

        val json = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
            explicitNulls = false
        }
    }
}

// Whether [element] is an entity with a state written as a string, empty or not.
private fun hasState(element: JsonElement): Boolean = ((element as? JsonObject)?.get("state") as? JsonPrimitive)?.isString == true
