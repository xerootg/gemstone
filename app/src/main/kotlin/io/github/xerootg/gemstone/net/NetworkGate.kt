package io.github.xerootg.gemstone.net

import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.UnknownHostException

/** A request not made because the phone has no network: it never left, so it is safe to make again. */
class NoNetwork : IOException("no network")

/** A request to an internet service not made because the phone's network does not reach the internet now. */
class NoInternet : IOException("no internet")

/**
 * Stops a request before it goes anywhere when the phone cannot reach where it is going: with no
 * network at all, every request fails at once, so no screen waits out a timeout to learn what the
 * phone already knows. With a local network only, a request still goes out (a server at home
 * answers over Wi-Fi whose router has lost its uplink), unless [needsInternet], for clients that
 * only ever talk to services on the internet.
 *
 * It throws before the request is written, so a write that must go once may be queued and sent
 * again later without any chance of having arrived twice.
 */
class NetworkGate(private val network: NetworkState, private val needsInternet: Boolean) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        when (network.reach.value) {
            Reach.None -> throw NoNetwork()
            Reach.Local -> if (needsInternet) throw NoInternet()
            Reach.Internet -> Unit
        }
        return chain.proceed(chain.request())
    }
}

/** Whether [error], or what caused it, is a request held back because the network does not reach. */
fun heldBack(error: Throwable): Boolean = generateSequence(error) { it.cause }.any { it is NoNetwork || it is NoInternet }

/**
 * Whether [error] means the request certainly never left the phone: held back for want of a
 * network, a name that could not be looked up, or a connection refused or with no route. A
 * timeout or a dropped connection may come after the request went out, so it never counts.
 */
fun neverLeft(error: Throwable): Boolean =
    heldBack(error) || error is UnknownHostException || error is ConnectException || error is NoRouteToHostException

/** [this] client for services only on the internet: it fails at once while only a local network is there. */
fun OkHttpClient.internetOnly(network: NetworkState): OkHttpClient = newBuilder().addInterceptor(NetworkGate(network, needsInternet = true)).build()
