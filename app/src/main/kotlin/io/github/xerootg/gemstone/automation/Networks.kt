package io.github.xerootg.gemstone.automation

import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * What the phone is connected to right now, as far as an action needs to know: whether there is
 * any network at all, and the Wi-Fi network if one is joined. [key] tells one set of networks
 * from another, so a way that worked a moment ago is tried first only while nothing has changed.
 */
data class NetNow(val any: Boolean, val wifi: WifiNow?, val key: String) {
    companion object {
        /** Nothing known about the networks: every address is tried as usual. */
        val UNKNOWN = NetNow(any = true, wifi = null, key = "")
    }
}

/**
 * The joined Wi-Fi network: whether Android found the internet through it, its name when the
 * launcher may read it (location access; otherwise null), and how to send a request through it
 * even when Android routes everything else elsewhere.
 */
data class WifiNow(val internet: Boolean, val name: String?, val binding: Binding?)

/** Ties requests made by a client to one network, whatever the phone's default network is. */
fun interface Binding {
    fun bind(builder: OkHttpClient.Builder): OkHttpClient.Builder
}

/** Where [NetNow] comes from: the phone's connectivity service, or a fixed answer in tests. */
fun interface Networks {
    fun now(): NetNow

    /** Asks afresh for the Wi-Fi name, once the launcher has just been allowed to read it. */
    fun readNamesAgain() {}

    companion object {
        /** For when the phone cannot say: never stops a request from being tried. */
        val Unknown = Networks { NetNow.UNKNOWN }
    }
}

/**
 * A time limit for one action or read, shared by every request it makes, so trying a second
 * address or following a redirect never stretches it. [clock] reads milliseconds.
 */
class Deadline(private val millis: Long, private val clock: () -> Long = { System.nanoTime() / 1_000_000 }) {
    private val start = clock()

    /** How much of the limit is left, never below zero. */
    fun left(): Long = (millis - (clock() - start)).coerceAtLeast(0)

    /** A limit for a part of this one: at most [cap] of what is left. */
    fun part(cap: Long): Deadline = Deadline(minOf(cap, left()), clock)
}

/**
 * [base] made to give up on its own once [deadline] runs out, connecting within [connect] at
 * most, and bound to [binding]'s network when there is one. A timeout set this way ends the
 * call inside OkHttp, so an action that was on its way still fails as one that may have arrived.
 */
fun timed(base: OkHttpClient, deadline: Deadline, connect: Long = Long.MAX_VALUE, binding: Binding? = null): OkHttpClient {
    // OkHttp reads a timeout of zero as none at all.
    val left = deadline.left().coerceAtLeast(1)
    val builder = base.newBuilder()
        .callTimeout(left, TimeUnit.MILLISECONDS)
        .connectTimeout(minOf(connect, left), TimeUnit.MILLISECONDS)
    return (binding?.bind(builder) ?: builder).build()
}
