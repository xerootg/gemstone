package io.github.xerootg.zunelauncher.sources

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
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
