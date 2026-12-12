package io.github.xerootg.gemstone.media

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import io.github.xerootg.gemstone.sources.signInStaysHome
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * How the player and the downloads read a stream from the network, on [http]'s connections.
 *
 * A stream's headers (a server's key or bearer token) go along on a redirect only on the same
 * server; a redirect elsewhere (a store the server hands its files to) is followed without them,
 * and so is one from https down to http. A server typed as http behind a proxy that moves it to
 * https on the usual ports plays with its sign-in, as its lists load. A catalogue's stream carries
 * no sign-in, only the agent and site its host expects, and those go along anywhere.
 *
 * No limit on the whole call, which would cut off a long stream; a server that stops answering
 * still ends the read after [TIMEOUT_SECONDS].
 */
@OptIn(UnstableApi::class)
fun streamHttp(http: OkHttpClient): HttpDataSource.Factory = OkHttpDataSource.Factory(
    http.newBuilder()
        .callTimeout(0, TimeUnit.SECONDS)
        .connectTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .readTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .build()
        .signInStaysHome(),
)

private const val TIMEOUT_SECONDS = 20L
