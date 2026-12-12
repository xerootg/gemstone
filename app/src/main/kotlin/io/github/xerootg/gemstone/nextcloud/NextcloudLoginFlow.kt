package io.github.xerootg.gemstone.nextcloud

import io.github.xerootg.gemstone.nextcloud.NextcloudClient.Companion.NextcloudJson
import io.github.xerootg.gemstone.nextcloud.NextcloudClient.Companion.body
import io.github.xerootg.gemstone.nextcloud.NextcloudClient.Companion.check
import io.github.xerootg.gemstone.nextcloud.NextcloudClient.Companion.send
import io.github.xerootg.gemstone.sources.ServerAddress
import kotlinx.serialization.Serializable
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Nextcloud's login flow v2. The launcher asks the server to start a sign-in, opens the page it
 * names in the owner's browser, and asks the server now and then, with the token it gave, whether
 * the owner has granted access yet. The owner signs in on the server's own page, through
 * whatever it uses (its OpenID provider included), so no password ever passes through the
 * launcher; once granted, the server hands over an app password made for this phone alone, once.
 */
class NextcloudLoginFlow(private val calls: NextcloudCalls) {
    /**
     * A sign-in started: [login] is the page to open in the browser, [token] what the server is
     * asked with, kept on disk only sealed (see NextcloudWaiting). Never printed whole.
     */
    class Started(val server: HttpUrl, val login: String, val token: String) {
        override fun toString() = "Started(${server.host})"
    }

    /**
     * The server answered as Nextcloud but put its sign-in page on another host ([host]), as one
     * set up under a second name does. The page is not opened; the owner is told the name to type.
     * The message leaves the host out, so it is safe to log.
     */
    class NamedElsewhere(val host: String) : Exception("nextcloud: sign-in page on another host")

    /**
     * The address was typed with plain http, and the server sends that to https on the same
     * host. The start is a POST, which is never sent again after a redirect, so the owner is
     * told to type the https address instead of being told the server is not Nextcloud.
     */
    class HttpsOnly : Exception("nextcloud: answers only over https")

    /** What one ask gave: not granted yet, or granted with the sign-in. */
    sealed interface Poll {
        data object Pending : Poll

        data class Granted(val login: NextcloudLogin) : Poll
    }

    /** Starts a sign-in on [server]. Sent once: each start makes a new sign-in at the server. */
    suspend fun start(server: HttpUrl): Started {
        val url = server.newBuilder().addPathSegment("index.php").addPathSegment("login").addPathSegment("v2").build()
        val request = Request.Builder().url(url).post(ByteArray(0).toRequestBody()).header("Accept", "application/json").build()
        val answer = send(calls.send, request) {
            if (it.isRedirect && movedToHttps(server, it.header("Location")?.let(url::resolve))) throw HttpsOnly()
            check(it)
            parse(body(it), StartAnswer.serializer())
        }
        val named = answer.login.toHttpUrlOrNull()
        if (named != null && named.host != server.host) throw NamedElsewhere(named.host)
        val login = pageToOpen(server, answer.login) ?: throw NextcloudException(NextcloudException.Kind.Failed)
        if (answer.poll.token.isBlank()) throw NextcloudException(NextcloudException.Kind.Failed)
        return Started(server, login, answer.poll.token)
    }

    /**
     * Asks once whether [started] has been granted. Sent once, as the server hands the app password
     * over only the first time it is asked after access is granted. The ask goes to the server's
     * own poll address under the address the owner typed, not to one the answer named: a server
     * behind a proxy often names itself over plain http, and the token must not cross unencrypted.
     * The server Nextcloud names in the answer is passed over for the same reason.
     */
    suspend fun poll(started: Started): Poll {
        val url = started.server.newBuilder().addPathSegment("index.php").addPathSegment("login").addPathSegment("v2").addPathSegment("poll").build()
        val request = Request.Builder().url(url).post(FormBody.Builder().add("token", started.token).build()).header("Accept", "application/json").build()
        return send(calls.send, request) { response ->
            // Not granted yet: the server says so with "not found" until it is.
            if (response.code == 404) return@send Poll.Pending
            check(response)
            val answer = parse(body(response), PollAnswer.serializer())
            if (answer.loginName.isBlank() || answer.appPassword.isBlank()) throw NextcloudException(NextcloudException.Kind.Failed, response.code)
            Poll.Granted(NextcloudLogin(started.server, answer.loginName, answer.appPassword))
        }
    }

    private fun <T> parse(text: String, serializer: kotlinx.serialization.KSerializer<T>): T = try {
        NextcloudJson.decodeFromString(serializer, text)
    } catch (e: Exception) {
        throw NextcloudException(NextcloudException.Kind.Failed)
    }

    @Serializable
    private class StartAnswer(val poll: PollPlace, val login: String)

    @Serializable
    private class PollPlace(val token: String, val endpoint: String = "")

    @Serializable
    private class PollAnswer(val server: String = "", val loginName: String = "", val appPassword: String = "")

    companion object {
        /** How long the server keeps a sign-in open for the owner to grant. */
        const val LIFETIME_MS = 20 * 60_000L

        /**
         * How long between asks while waiting. Each ask is sent once on a fresh connection, so
         * this stays long enough not to make hundreds of handshakes over the twenty minutes,
         * and short enough that the page signs in soon after access is granted.
         */
        const val EVERY_MS = 5_000L

        /** The server's address as typed, made whole, with the paths its web pages add taken off if copied along. */
        fun server(typed: String): HttpUrl? = ServerAddress.of(typed) { segments ->
            val cut = segments.indexOfFirst { it == "index.php" || it == "apps" || it == "login" || it == "remote.php" || it == "ocs" }
            if (cut >= 0) segments.take(cut) else segments
        }

        // Whether a redirect from plain-http [server] goes to https on the same host.
        private fun movedToHttps(server: HttpUrl, to: HttpUrl?) = !server.isHttps && to != null && to.isHttps && to.host == server.host

        /**
         * The page the answer names, if it is a web page on the same host as [server]; over https
         * whenever the server was reached over https, as a proxy may have the server name itself
         * over plain http. Null for anything else, which is never opened.
         */
        fun pageToOpen(server: HttpUrl, named: String): String? {
            val page = named.toHttpUrlOrNull() ?: return null
            if (page.host != server.host) return null
            if (!server.isHttps || page.isHttps) return page.toString()
            return page.newBuilder().scheme("https").port(server.port).build().toString()
        }
    }
}
