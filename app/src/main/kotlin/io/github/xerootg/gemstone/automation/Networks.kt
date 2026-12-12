package io.github.xerootg.gemstone.automation

import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * What the phone is connected to right now, as far as an action needs to know: whether there is
 * any network at all, and the Wi-Fi network if one is joined. [key] tells one set of networks
 * from another, so how the last call went is told apart by the networks it was made on.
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

/**
 * The home Wi-Fi names typed between commas, each as [sameWifi] compares it: spaces around a
 * name dropped, empty ones and repeats left out.
 */
fun wifiNames(typed: String): List<String> = typed.split(',').map(::wifiKey).filter { it.isNotEmpty() }.distinctBy { it.lowercase() }

/**
 * Whether two Wi-Fi names stand for the same network: spaces around either are ignored, as the
 * names are kept without them, and so is case, so a name typed with the wrong case still matches.
 */
fun sameWifi(a: String, b: String): Boolean = wifiKey(a).equals(wifiKey(b), ignoreCase = true)

// One rule for a name, typed or read from the phone, wherever names are kept or compared.
private fun wifiKey(name: String) = name.trim()

/** Ties requests made by a client to one network, whatever the phone's default network is. */
fun interface Binding {
    fun bind(builder: OkHttpClient.Builder): OkHttpClient.Builder
}

/** Where [NetNow] comes from: the phone's connectivity service, or a fixed answer in tests. */
fun interface Networks {
    fun now(): NetNow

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

/**
 * Whether [host] is written as an address of a private network (10/8, 172.16/12, 192.168/16, or
 * an IPv6 unique local or link-local address): such an address can only be on the network the
 * phone has joined, so a request to it goes through the Wi-Fi network, as Home Assistant's home
 * address does. Names are not looked up for this: only an address written out counts.
 */
fun privateAddress(host: String): Boolean {
    val v4 = host.split('.').takeIf { it.size == 4 }?.map { it.toIntOrNull() ?: return false }
    if (v4 != null) {
        if (v4.any { it !in 0..255 }) return false
        return v4[0] == 10 || (v4[0] == 172 && v4[1] in 16..31) || (v4[0] == 192 && v4[1] == 168)
    }
    val v6 = host.removeSurrounding("[", "]").lowercase()
    if (':' !in v6) return false
    // The first group by its value, not its text: "fd::1" starts with group 00fd, which is public.
    val first = v6.substringBefore(':').takeIf { it.length in 1..4 }?.toIntOrNull(16) ?: return false
    return first and 0xfe00 == 0xfc00 || first and 0xffc0 == 0xfe80
}
