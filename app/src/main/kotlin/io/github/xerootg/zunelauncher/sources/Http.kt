package io.github.xerootg.zunelauncher.sources

import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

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
