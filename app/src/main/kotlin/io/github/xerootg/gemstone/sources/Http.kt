package io.github.xerootg.gemstone.sources

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resumeWithException

/**
 * The one HTTP client for server sources and their artwork, so every call has the same
 * timeouts: a dead server or a slow link ends a call with an error the screen can show, and
 * never hangs it. The whole call is held to twenty seconds, which also bounds how long the
 * merged library waits for a slow server before showing the phone's own music. Certificates
 * are checked as the phone checks them; see the network security config for which it trusts.
 */
fun sourceHttpClient(): OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(5, TimeUnit.SECONDS)
    .readTimeout(15, TimeUnit.SECONDS)
    .writeTimeout(15, TimeUnit.SECONDS)
    .callTimeout(20, TimeUnit.SECONDS)
    .build()

/**
 * Whether a request that carries a sign-in may follow a redirect [from] one address [to]
 * another: the same host, and the same port over the same scheme, or plain http on its usual
 * port moving to https on its usual port; never from https down to http.
 */
fun redirectFollowable(from: HttpUrl, to: HttpUrl): Boolean = when {
    to.host != from.host -> false
    from.scheme == to.scheme -> to.port == from.port
    else -> !from.isHttps && from.port == 80 && to.port == 443
}

/**
 * The headers a caller may set that say nothing about who is asking: the client's agent, which
 * part of a file it wants, what it accepts, and the site a stream host expects the request from.
 * Only these go along when a redirect leaves the server; any other header (Authorization, a key
 * in a header of its own such as `x-api-key`, a cookie, a refresh token) may be a sign-in.
 */
private val HARMLESS = setOf(
    "accept", "accept-encoding", "accept-language", "cache-control", "icy-metadata",
    "if-range", "origin", "pragma", "range", "referer", "user-agent",
)

/**
 * Follows redirects for a client built with redirects off, so that a sign-in carried in a header
 * never reaches another server: OkHttp itself would carry every header but Authorization to
 * whatever host a redirect names, and Media3's own HTTP source carries every one. A redirect
 * [redirectFollowable] allows keeps the request as it was. One to anywhere else is followed with
 * only the [HARMLESS] headers when [elsewhere] is set, and comes back as the answer when it is
 * not; once dropped, a header stays dropped for the rest of the chain, so a hop back to the first
 * server does not bring it back.
 *
 * A GET or HEAD follows any redirect. Any other request follows only a 307 or 308, which keep the
 * method and the body, and only on the same server: the body may be a sign-in form, and turning
 * it into a GET, as OkHttp would on a 301 to 303, only ever lands on a page the caller cannot read.
 */
class SignedRedirects private constructor(private val elsewhere: Boolean) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        var request = chain.request()
        var response = chain.proceed(request)
        repeat(MOST) {
            if (!response.isRedirect) return response
            val next = followUp(request, response) ?: return response
            response.close()
            request = next
            response = chain.proceed(request)
        }
        return response
    }

    private fun followUp(request: Request, response: Response): Request? {
        val target = response.header("Location")?.let(request.url::resolve) ?: return null
        val home = redirectFollowable(request.url, target)
        val plain = request.method == "GET" || request.method == "HEAD"
        val keepsMethod = response.code == HTTP_TEMPORARY_REDIRECT || response.code == HTTP_PERMANENT_REDIRECT
        when {
            !home && !elsewhere -> return null
            plain -> {}
            !keepsMethod || !home || request.body?.isOneShot() == true -> return null
        }
        return request.newBuilder().url(target).apply {
            if (!home) headers(request.headers.harmlessOnly())
        }.build()
    }

    private fun Headers.harmlessOnly(): Headers =
        Headers.Builder().also { kept -> forEach { (name, value) -> if (name.lowercase() in HARMLESS) kept.add(name, value) } }.build()

    companion object {
        private const val MOST = 5
        private const val HTTP_TEMPORARY_REDIRECT = 307
        private const val HTTP_PERMANENT_REDIRECT = 308

        /** Redirects to another server come back as the answer; see [sameServerOnly]. */
        val SameServer = SignedRedirects(elsewhere = false)

        /** Redirects to another server are followed without a sign-in; see [signInStaysHome]. */
        val SignInStaysHome = SignedRedirects(elsewhere = true)
    }
}

/**
 * [this] client made to follow redirects only on the same server, for API calls: an answer from
 * another server (a proxy's sign-in page, say) is of no use to them, so it is not asked for.
 */
fun OkHttpClient.sameServerOnly(): OkHttpClient = withRedirects(SignedRedirects.SameServer)

/**
 * [this] client made to follow redirects anywhere, but with a sign-in only on the same server, for
 * streams, pictures and the servers' own calls: a file the server hands to a store elsewhere still
 * loads, and the store never sees the key.
 */
fun OkHttpClient.signInStaysHome(): OkHttpClient = withRedirects(SignedRedirects.SignInStaysHome)

/**
 * [this] client made to follow no redirect at all, for calls whose redirect the caller reads
 * itself or that must reach the network only once: the redirect comes back as the answer.
 */
fun OkHttpClient.followsNoRedirects(): OkHttpClient = newBuilder()
    .followRedirects(false)
    .followSslRedirects(false)
    .apply { interceptors().removeAll { it is SignedRedirects } }
    .build()

// A client has one rule for redirects: the last one set replaces any it had.
private fun OkHttpClient.withRedirects(rule: SignedRedirects): OkHttpClient = newBuilder()
    .followRedirects(false)
    .followSslRedirects(false)
    .apply { interceptors().removeAll { it is SignedRedirects } }
    .addInterceptor(rule)
    .build()

/**
 * Makes [request] and hands the answer to [read], which runs on the IO dispatcher and may
 * read the body. A coroutine cancelled while waiting (a row scrolled away, a page left)
 * cancels the call itself, so a fling through a long list does not leave a trail of requests
 * running to completion behind it; so does one cancelled while [read] is still taking in the
 * body, which would otherwise hold its caller until the body ends or times out. Failures come
 * out as the IOException OkHttp gives.
 */
suspend fun <T> OkHttpClient.fetch(request: Request, read: (Response) -> T): T {
    val call = newCall(request)
    val reply = suspendCancellableCoroutine { waiting ->
        waiting.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = waiting.resumeWithException(e)

            override fun onResponse(call: Call, response: Response) = waiting.resume(response) { _, answer, _ -> answer.close() }
        })
    }
    return reply.use { answer ->
        coroutineScope {
            // Read beside this coroutine, so a cancel here can end the call and with it a read
            // blocked on the body, rather than waiting for it.
            val reading = async(Dispatchers.IO) { read(answer) }
            try {
                reading.await()
            } catch (e: CancellationException) {
                call.cancel()
                throw e
            }
        }
    }
}
