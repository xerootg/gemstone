package io.github.xerootg.gemstone.nextcloud

import io.github.xerootg.gemstone.automation.ActionHttp
import io.github.xerootg.gemstone.sources.fetch
import io.github.xerootg.gemstone.sources.followsNoRedirects
import io.github.xerootg.gemstone.sources.sameServerOnly
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * A failed call to the server, by kind. The message names only the kind and the status, never an
 * address, a user or a password, so it is safe to log.
 */
class NextcloudException(val kind: Kind, val status: Int = 0) : Exception("nextcloud: $kind $status") {
    enum class Kind {
        /** The server turned the app password down: it was deleted there, so sign in again. */
        SignedOut,

        /** No answer: offline, or the server is out of reach. */
        Offline,

        /** Any other error, an answer too large, or one that is not Nextcloud's. */
        Failed,
    }
}

/**
 * What a sign-in gives: the server (the address the owner typed, made whole), the name to sign in
 * with, and the app password made for this phone. Never printed whole: its text names no password.
 */
class NextcloudLogin(val server: HttpUrl, val loginName: String, val appPassword: String) {
    override fun equals(other: Any?) = other is NextcloudLogin && other.server == server && other.loginName == loginName && other.appPassword == appPassword

    override fun hashCode() = 31 * (31 * server.hashCode() + loginName.hashCode()) + appPassword.hashCode()

    override fun toString() = "NextcloudLogin(${server.host}, password hidden)"
}

/**
 * The two HTTP clients every Nextcloud call goes through, each naming the launcher as its user
 * agent, so the app password made at sign-in is listed as "gemstone" in Nextcloud's devices and
 * sessions and the server's logs say who asked. [read] may retry, and follows a redirect only on
 * the same server, as calls carry the app password. [send] reaches the network at most once per
 * call (see ActionHttp), for answers the server gives only once (a sign-in's app password) and for
 * changes, and follows no redirect at all: following one would be a second request, which it
 * never makes, so the redirect comes back as the answer for the caller to read (a plain-http
 * address moved to https says to type https). Every call is held to [CALL_SECONDS], so a dead
 * server ends it with an error.
 */
class NextcloudCalls(base: OkHttpClient) {
    private val named = base.newBuilder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .callTimeout(CALL_SECONDS, TimeUnit.SECONDS)
        .addInterceptor(Interceptor { it.proceed(it.request().newBuilder().header("User-Agent", USER_AGENT).build()) })
        .build()
    val read: OkHttpClient = ActionHttp(named.sameServerOnly()).read
    val send: OkHttpClient = ActionHttp(named.followsNoRedirects()).send

    companion object {
        /** The name the launcher goes by; Nextcloud shows it as the app password's name. */
        const val USER_AGENT = "gemstone"
        const val CALL_SECONDS = 20L

        /** No answer the launcher reads from Nextcloud's API is near this large; one that is, is not read. */
        const val MOST_BYTES = 1L shl 20
    }
}

/**
 * The small Nextcloud client every Nextcloud feature shares: OCS calls answered in JSON, the
 * address WebDAV files live under, and deleting the app password. Each call names the sign-in it
 * is made with, as the owner may sign in again meanwhile.
 */
class NextcloudClient(val calls: NextcloudCalls) {
    /** The `data` of an OCS GET at [path] under `ocs/v2.php`, with [query] added. */
    suspend fun ocs(login: NextcloudLogin, path: List<String>, query: Map<String, String> = emptyMap()): JsonElement {
        val url = login.server.newBuilder().apply {
            addPathSegment("ocs")
            addPathSegment("v2.php")
            path.forEach(::addPathSegment)
            query.forEach { (key, value) -> addQueryParameter(key, value) }
            addQueryParameter("format", "json")
        }.build()
        val text = send(calls.read, ocsRequest(url, login).get().build()) { response ->
            refusal(response)
            check(response)
            body(response)
        }
        return try {
            NextcloudJson.parseToJsonElement(text).jsonObject.getValue("ocs").jsonObject.getValue("data")
        } catch (e: Exception) {
            throw NextcloudException(NextcloudException.Kind.Failed)
        }
    }

    /** The signed-in user's own facts: who, and the id their files are kept under. */
    suspend fun user(login: NextcloudLogin): NextcloudUser = NextcloudUser.of(ocs(login, listOf("cloud", "user")))

    /** What the server says of itself: its version, among much a later feature may read. */
    suspend fun capabilities(login: NextcloudLogin): NextcloudCapabilities = NextcloudCapabilities.of(ocs(login, listOf("cloud", "capabilities")))

    /**
     * Deletes [login]'s app password at the server, so it can never be used again. Sent once.
     * Counted as deleted only when the answer is Nextcloud's own OCS success, and as refused
     * (already gone) only when the refusal is Nextcloud's own OCS answer: a page some proxy
     * answers with in its place, success or refusal, leaves the app password to be asked about again.
     */
    suspend fun deleteAppPassword(login: NextcloudLogin) {
        val url = login.server.newBuilder().addPathSegment("ocs").addPathSegment("v2.php").addPathSegment("core").addPathSegment("apppassword")
            .addQueryParameter("format", "json").build()
        val status = send(calls.send, ocsRequest(url, login).delete().build()) { response ->
            refusal(response)
            check(response)
            ocsMeta(body(response))?.get("status")?.jsonPrimitive?.contentOrNull
        }
        if (status != "ok") throw NextcloudException(NextcloudException.Kind.Failed)
    }

    // A refusal (401) is read, to tell Nextcloud's own, which means the app password is no
    // longer good, from one by anything in front of it, such as a proxy asking for its own
    // sign-in, which says nothing about the app password and is a failure like any other.
    private fun refusal(response: Response) {
        if (response.code != 401) return
        val ours = try {
            ocsMeta(body(response)) != null
        } catch (e: NextcloudException) {
            false
        }
        throw NextcloudException(if (ours) NextcloudException.Kind.SignedOut else NextcloudException.Kind.Failed, 401)
    }

    // The OCS envelope's meta, or null when the text is not an OCS answer.
    private fun ocsMeta(text: String): JsonObject? = try {
        NextcloudJson.parseToJsonElement(text).jsonObject.getValue("ocs").jsonObject.getValue("meta").jsonObject
    } catch (e: Exception) {
        null
    }

    /**
     * Where [user]'s files are reached over WebDAV, ending in a slash. [user] must be the id the
     * server gave in `cloud/user` (see [NextcloudAccount.userId] once the account has been read):
     * the name signed in with may be an email address, which is not where the files are.
     */
    fun webDav(server: HttpUrl, user: String): HttpUrl = server.newBuilder()
        .addPathSegment("remote.php").addPathSegment("dav").addPathSegment("files").addPathSegment(user).addPathSegment("")
        .build()

    private fun ocsRequest(url: HttpUrl, login: NextcloudLogin) = Request.Builder().url(url)
        .header("OCS-APIRequest", "true")
        .header("Accept", "application/json")
        .header("Authorization", Credentials.basic(login.loginName, login.appPassword, Charsets.UTF_8))

    companion object {
        internal val NextcloudJson = Json { ignoreUnknownKeys = true }

        // A call, with no answer at all turned into the kind that says so.
        internal suspend fun <T> send(client: OkHttpClient, request: Request, read: (Response) -> T): T = try {
            client.fetch(request, read)
        } catch (e: IOException) {
            throw NextcloudException(NextcloudException.Kind.Offline)
        }

        internal fun check(response: Response) {
            if (response.isSuccessful) return
            throw NextcloudException(if (response.code == 401) NextcloudException.Kind.SignedOut else NextcloudException.Kind.Failed, response.code)
        }

        /** The answer's text, read only as far as [NextcloudCalls.MOST_BYTES]; a larger one fails. */
        internal fun body(response: Response): String {
            val body = response.body ?: throw NextcloudException(NextcloudException.Kind.Failed, response.code)
            val most = NextcloudCalls.MOST_BYTES
            if (body.contentLength() > most || body.source().request(most + 1)) throw NextcloudException(NextcloudException.Kind.Failed, response.code)
            return body.source().readUtf8()
        }
    }
}

/** The signed-in user: [id] names their files, [displayName] is what the server shows. */
data class NextcloudUser(val id: String, val displayName: String) {
    companion object {
        /** Read from `cloud/user`'s data; servers have named the display name both ways. */
        fun of(data: JsonElement): NextcloudUser {
            val obj = data as? JsonObject ?: throw NextcloudException(NextcloudException.Kind.Failed)
            val id = obj.text("id") ?: throw NextcloudException(NextcloudException.Kind.Failed)
            return NextcloudUser(id, obj.text("display-name") ?: obj.text("displayname") ?: id)
        }
    }
}

/** What the server says of itself; only its version so far. */
data class NextcloudCapabilities(val version: String) {
    companion object {
        /** Read from `cloud/capabilities`'s data: the version's own text, or its numbers when it gives none. */
        fun of(data: JsonElement): NextcloudCapabilities {
            val version = (data as? JsonObject)?.get("version") as? JsonObject ?: throw NextcloudException(NextcloudException.Kind.Failed)
            val text = version.text("string")
                ?: listOf("major", "minor", "micro").mapNotNull { version.text(it) }.takeIf { it.isNotEmpty() }?.joinToString(".")
                ?: throw NextcloudException(NextcloudException.Kind.Failed)
            return NextcloudCapabilities(text)
        }
    }
}

// A field as text, numbers included; null when missing, null or blank.
private fun JsonObject.text(key: String): String? =
    (get(key) as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.takeIf { it.isNotBlank() }
