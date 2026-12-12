package io.github.xerootg.gemstone.todo.vikunja

import io.github.xerootg.gemstone.media.SourceTrouble
import io.github.xerootg.gemstone.net.classify
import io.github.xerootg.gemstone.net.neverLeft
import io.github.xerootg.gemstone.sources.fetch
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Cookie
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException

/**
 * A failed call to the server, by kind. The message names only the kind and the status, never an
 * address, a token or anything a task says, so it is safe to log.
 */
class VikunjaException(val kind: Kind, val status: Int = 0, val notSent: Boolean = false, val noNetwork: Boolean = false) : Exception("vikunja: $kind $status") {
    enum class Kind {
        /** The server turned the sign-in down (or its renewal): the owner has to sign in again. */
        SignedOut,

        /** No answer: offline, or the server is out of reach. */
        Offline,

        /** It has no such call: an older or newer version. */
        Missing,

        /** Any other error, or an answer that is not Vikunja's. */
        Failed,
    }
}

/** What a sign-in or a renewal gives: the JWT, and the refresh token that renews it on servers that issue one. */
data class Issued(val jwt: String, val refresh: String?)

/**
 * Vikunja's API, version 1, the calls a to-do client needs, as its own web pages make them.
 * Neither client may carry a JWT to another host on a redirect (see sameServerOnly). Reads go
 * through [http], which may retry; sign-ins, renewals and changes through [once], which must
 * reach the network at most once per call (see ActionHttp), so a spent refresh token is never
 * sent again and a task is never added twice. Every call names its server, as the owner may
 * change it; [server] is the address without the API's path.
 */
class VikunjaApi(private val http: OkHttpClient, private val once: OkHttpClient) {
    /** The server's public facts, which say how to sign in. */
    suspend fun info(server: HttpUrl): VikunjaInfo = call(get(api(server, "info")), VikunjaInfo.serializer())

    /** Trades an OpenID Connect code for a sign-in, naming the same return address the code was asked with. */
    suspend fun openIdCallback(server: HttpUrl, provider: String, code: String, redirect: String): Issued {
        val body = buildJsonObject {
            put("code", code)
            put("redirect_url", redirect)
        }
        return issued(post(api(server, "auth", "openid", provider, "callback"), body))
    }

    /** Signs in with a user name and password, asking for the longer session; [totp] only when the account uses one. */
    suspend fun login(server: HttpUrl, user: String, password: String, totp: String): Issued {
        val body = buildJsonObject {
            put("username", user)
            put("password", password)
            put("long_token", true)
            if (totp.isNotBlank()) put("totp_passcode", totp.trim())
        }
        return issued(post(api(server, "login"), body))
    }

    /** Older servers: a JWT still valid traded for a fresh one. An answer with no JWT fails, so the one kept is not written over. */
    suspend fun renew(server: HttpUrl, jwt: String): Issued =
        issued(post(api(server, "user", "token"), JsonObject(emptyMap()), jwt)).copy(refresh = null)

    /** Newer servers: the refresh token traded for a fresh JWT and the next refresh token (each is used once). */
    suspend fun refresh(server: HttpUrl, refresh: String): Issued {
        val request = post(api(server, "user", "token", "refresh"), JsonObject(emptyMap())).newBuilder()
            .header("Cookie", "$REFRESH_COOKIE=$refresh").build()
        return issued(request)
    }

    /** Ends the session at the server. */
    suspend fun logout(server: HttpUrl, jwt: String) {
        send(post(api(server, "user", "logout"), JsonObject(emptyMap()), jwt), once) { check(it) }
    }

    internal suspend fun user(server: HttpUrl, jwt: String): VikunjaUser = call(get(api(server, "user"), jwt), VikunjaUser.serializer())

    /**
     * Every project, leaving out the server's own views (Favorites, saved filters), which hold no
     * tasks of their own. Once each, as a project added during the read can push one onto the next page too.
     */
    suspend fun projects(server: HttpUrl, jwt: String): List<VikunjaProject> =
        pages(server, jwt, listOf("projects"), emptyMap(), VikunjaProject.serializer()).filter { it.id > 0 }.distinctBy { it.id }

    /**
     * Every task not done across the owner's projects. Newer servers list them at "tasks", older
     * ones at "tasks/all"; servers older still ignore the filter, so done ones are dropped here too.
     * Pages are read one after another, so a task that joins the open set meanwhile can push the
     * last one of a page onto the next: each task is kept once.
     */
    internal suspend fun openTasks(server: HttpUrl, jwt: String): List<VikunjaTask> {
        val query = mapOf("filter" to "done = false", "sort_by" to "due_date", "order_by" to "asc")
        val tasks = try {
            pages(server, jwt, listOf("tasks"), query, VikunjaTask.serializer())
        } catch (e: VikunjaException) {
            if (e.kind != VikunjaException.Kind.Missing) throw e
            pages(server, jwt, listOf("tasks", "all"), query, VikunjaTask.serializer())
        }
        return tasks.filter { !it.done }.distinctBy { it.id }
    }

    /**
     * The tasks made last, newest first, done or not: one page, enough to find a task this phone
     * made moments ago, even one ticked done elsewhere since.
     */
    internal suspend fun recentTasks(server: HttpUrl, jwt: String): List<VikunjaTask> {
        val query = mapOf("sort_by" to "created", "order_by" to "desc")
        val tasks = try {
            pages(server, jwt, listOf("tasks"), query, VikunjaTask.serializer(), most = 1)
        } catch (e: VikunjaException) {
            if (e.kind != VikunjaException.Kind.Missing) throw e
            pages(server, jwt, listOf("tasks", "all"), query, VikunjaTask.serializer(), most = 1)
        }
        return tasks.distinctBy { it.id }
    }

    /** One task whole, as the server keeps it. */
    suspend fun task(server: HttpUrl, jwt: String, id: Long): JsonObject = call(get(api(server, "tasks", id.toString()), jwt), JsonObject.serializer())

    /** Writes [task] whole over task [id]: the server sets every field it is sent, so it is sent every field it gave. */
    suspend fun update(server: HttpUrl, jwt: String, id: Long, task: JsonObject): JsonObject =
        call(post(api(server, "tasks", id.toString()), task, jwt), JsonObject.serializer(), once)

    /** Adds a task to [project]: [body] holds its title, and its due date when it has one. */
    internal suspend fun create(server: HttpUrl, jwt: String, project: Long, body: JsonObject): VikunjaTask =
        call(put(api(server, "projects", project.toString(), "tasks"), body, jwt), VikunjaTask.serializer(), once)

    // Pages of [perPage] until one comes back short or the server says it was the last; capped,
    // so a server that never says stops being asked. Reaching the cap first fails the read, so a
    // part of the tasks never stands in for all of them.
    // Every page, or the first [most] of them when fewer are wanted.
    private suspend fun <T> pages(server: HttpUrl, jwt: String, path: List<String>, query: Map<String, String>, item: KSerializer<T>, most: Int = MOST_PAGES): List<T> {
        val all = ArrayList<T>()
        for (page in 1..most) {
            val url = api(server, *path.toTypedArray()).newBuilder().apply {
                query.forEach { (key, value) -> addQueryParameter(key, value) }
                addQueryParameter("page", page.toString())
                addQueryParameter("per_page", PER_PAGE.toString())
            }.build()
            val (items, last) = send(get(url, jwt)) { response ->
                check(response)
                val text = response.body?.string().orEmpty()
                val items = parse(text, ListSerializer(item))
                // The server's count of pages is the one to follow; a short page ends it only when it gives none.
                val total = response.header("x-pagination-total-pages")?.toIntOrNull()
                items to (items.isEmpty() || if (total != null) page >= total else items.size < PER_PAGE)
            }
            all += items
            if (last || most < MOST_PAGES && page == most) return all
        }
        throw VikunjaException(VikunjaException.Kind.Failed)
    }

    // Sign-ins and renewals, each sent once.
    private suspend fun issued(request: Request): Issued = send(request, once) { response ->
        check(response)
        val token = parse(response.body?.string().orEmpty(), VikunjaToken.serializer()).token
        if (token.isEmpty()) throw VikunjaException(VikunjaException.Kind.Failed, response.code)
        Issued(token, refreshCookie(response))
    }

    private suspend fun <T> call(request: Request, serializer: KSerializer<T>, client: OkHttpClient = http): T = send(request, client) { response ->
        check(response)
        parse(response.body?.string().orEmpty(), serializer)
    }

    // A call, with no answer at all turned into the kind that says so, and whether it is certain
    // the request never left: held back with no network, or no connection made at all.
    private suspend fun <T> send(request: Request, client: OkHttpClient = http, read: (Response) -> T): T = try {
        client.fetch(request, read)
    } catch (e: IOException) {
        throw VikunjaException(VikunjaException.Kind.Offline, notSent = neverLeft(e), noNetwork = classify(e) == SourceTrouble.Offline)
    }

    private fun check(response: Response) {
        val kind = when {
            response.isSuccessful -> return
            response.code == 401 -> VikunjaException.Kind.SignedOut
            response.code == 404 || response.code == 405 -> VikunjaException.Kind.Missing
            else -> VikunjaException.Kind.Failed
        }
        throw VikunjaException(kind, response.code)
    }

    private fun <T> parse(text: String, serializer: KSerializer<T>): T = try {
        VikunjaJson.decodeFromString(serializer, text)
    } catch (e: SerializationException) {
        throw VikunjaException(VikunjaException.Kind.Failed)
    } catch (e: IllegalArgumentException) {
        throw VikunjaException(VikunjaException.Kind.Failed)
    }

    private fun api(server: HttpUrl, vararg path: String): HttpUrl =
        server.newBuilder().apply {
            addPathSegment("api")
            addPathSegment("v1")
            path.forEach(::addPathSegment)
        }.build()

    private fun get(url: HttpUrl, jwt: String? = null) = Request.Builder().url(url).bearer(jwt).build()

    private fun post(url: HttpUrl, body: JsonObject, jwt: String? = null) =
        Request.Builder().url(url).post(body.toString().toRequestBody(JSON)).bearer(jwt).build()

    private fun put(url: HttpUrl, body: JsonObject, jwt: String) =
        Request.Builder().url(url).put(body.toString().toRequestBody(JSON)).bearer(jwt).build()

    private fun Request.Builder.bearer(jwt: String?) = apply { if (jwt != null) header("Authorization", "Bearer $jwt") }

    companion object {
        /** The cookie newer servers carry the refresh token in. */
        const val REFRESH_COOKIE = "vikunja_refresh_token"
        private const val PER_PAGE = 50
        private const val MOST_PAGES = 40
        private val JSON = "application/json".toMediaType()

        /** The refresh token a response sets, or null when it sets none (older servers) or clears it. */
        fun refreshCookie(response: Response): String? =
            Cookie.parseAll(response.request.url, response.headers).firstOrNull { it.name == REFRESH_COOKIE }?.value?.takeIf { it.isNotEmpty() }
    }
}
