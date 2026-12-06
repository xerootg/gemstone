package io.github.xerootg.zunelauncher.sources

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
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
 * Follows a GET's redirects only where [redirectFollowable] allows, for a client built with
 * redirects off: OkHttp itself would carry every header but Authorization to whatever host a
 * redirect names, a key in a header of its own included, so a proxy sending the phone to a
 * sign-in page elsewhere would be handed the key. A redirect anywhere else comes back as the
 * answer, which callers treat as a failure.
 */
object SameServerRedirects : Interceptor {
    private const val MOST = 5

    override fun intercept(chain: Interceptor.Chain): Response {
        var request = chain.request()
        var response = chain.proceed(request)
        repeat(MOST) {
            if (!response.isRedirect || request.method != "GET") return response
            val target = response.header("Location")?.let(request.url::resolve) ?: return response
            if (!redirectFollowable(request.url, target)) return response
            response.close()
            request = request.newBuilder().url(target).build()
            response = chain.proceed(request)
        }
        return response
    }
}

/** [this] client made to follow redirects only on the same server; see [SameServerRedirects]. */
fun OkHttpClient.sameServerOnly(): OkHttpClient =
    newBuilder().followRedirects(false).followSslRedirects(false).addInterceptor(SameServerRedirects).build()

/**
 * Makes [request] and hands the answer to [read], which runs on the IO dispatcher and may
 * read the body. A coroutine cancelled while waiting (a row scrolled away, a page left)
 * cancels the call itself, so a fling through a long list does not leave a trail of requests
 * running to completion behind it. Failures come out as the IOException OkHttp gives.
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
    return reply.use { withContext(Dispatchers.IO) { read(it) } }
}
