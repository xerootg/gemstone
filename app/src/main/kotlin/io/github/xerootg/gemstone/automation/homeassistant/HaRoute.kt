package io.github.xerootg.gemstone.automation.homeassistant

import io.github.xerootg.gemstone.automation.ActionException
import io.github.xerootg.gemstone.automation.Deadline
import io.github.xerootg.gemstone.automation.Failure
import io.github.xerootg.gemstone.automation.NetNow
import io.github.xerootg.gemstone.automation.Networks
import io.github.xerootg.gemstone.automation.timed
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import okhttp3.HttpUrl
import okhttp3.OkHttpClient

/**
 * A server's addresses: [outside], the one that works from anywhere, and [home], an optional one
 * on the home network that keeps working when the home's internet does not. [homeWifi] names the
 * Wi-Fi networks [home] is tried on; empty means any network.
 */
data class HaAddresses(val outside: HttpUrl, val home: HttpUrl? = null, val homeWifi: List<String> = emptyList())

/** Which of the two addresses a request went to. */
enum class Way { HOME, OUTSIDE }

/** One address to try, and whether to send it through the Wi-Fi network rather than the phone's default. */
data class Attempt(val way: Way, val base: HttpUrl, val throughWifi: Boolean)

/** The addresses to try, in order, and whether reads may try them all at once. None at all means no network. */
data class Plan(val attempts: List<Attempt>, val race: Boolean)

/** How the last call went: the way that worked, on which networks, or that every way failed. */
data class LastWay(val way: Way?, val network: String, val failed: Boolean)

/**
 * The plan for the next call on [net], after [last]. With no network at all, nothing is tried.
 * The home address is tried only while it is set, and while the phone is on one of the home
 * Wi-Fi networks when those are named and their names can be read (when they cannot, it is
 * tried anyway: it fails quickly where it is not). It always goes through the Wi-Fi network when
 * there is one: the home network is only ever reached that way, while the phone's default may be
 * a VPN whose tunnel dies with the home's internet, or mobile data once Android gives up on the
 * Wi-Fi, and Android may still count the Wi-Fi as online for a while after its internet is gone.
 *
 * The home address comes first, unless the outside one worked last on these same networks; and
 * once every way failed on these same networks, reads try both at once, so whichever comes back
 * first is used. On other networks than last time, the home address simply comes first again.
 */
fun planRoute(addresses: HaAddresses, net: NetNow, last: LastWay?): Plan {
    if (!net.any) return Plan(emptyList(), race = false)
    val outside = Attempt(Way.OUTSIDE, addresses.outside, throughWifi = false)
    val home = addresses.home?.takeIf { it != addresses.outside && homeAllowed(addresses.homeWifi, net) }
        ?.let { Attempt(Way.HOME, it, throughWifi = net.wifi != null) }
        ?: return Plan(listOf(outside), race = false)
    return when {
        last == null -> Plan(listOf(home, outside), race = false)
        last.network != net.key -> Plan(listOf(home, outside), race = false)
        last.failed -> Plan(listOf(home, outside), race = true)
        last.way == Way.OUTSIDE -> Plan(listOf(outside, home), race = false)
        else -> Plan(listOf(home, outside), race = false)
    }
}

// Named home networks limit the home address only when the phone can tell where it is. A name
// matches whatever its case, so a name typed with the wrong case still finds the home network.
private fun homeAllowed(names: List<String>, net: NetNow): Boolean {
    if (names.isEmpty()) return true
    val wifi = net.wifi ?: return false
    val name = wifi.name ?: return true
    return names.any { it.equals(name, ignoreCase = true) }
}

/**
 * Sends a server's requests to whichever of its addresses answers, by [planRoute], and remembers
 * how it went. Each try connects within [homeConnect] at home, where an address that is not there
 * should not be waited for, a read there takes at most [homeCall], and every try of one call
 * shares the call's [Deadline].
 *
 * A read moves on to the next address on any failure to get an answer, and on an error sent from
 * the home address, which away from home may be some other device at the same address; the home
 * server's error is kept should every other way fail too. An action moves on only
 * when it surely never left (no connection was made), so it never reaches the server twice; one
 * that may have arrived is reported as such and goes nowhere else. Actions are never raced.
 */
internal class HaRoute(
    val addresses: HaAddresses,
    private val networks: Networks,
    private val homeConnect: Long = HOME_CONNECT_MS,
    private val homeCall: Long = HOME_CALL_MS,
) {
    // How the last call went: a flow, so the screens that say which address is in use follow it.
    private val way = MutableStateFlow<LastWay?>(null)

    /** How the last call went, for the screens to say which address is in use. */
    val lastWay: StateFlow<LastWay?> = way

    private var last: LastWay?
        get() = way.value
        set(value) {
            way.value = value
        }

    /** Makes a read through [base], by the plan; [call] makes it at one address with a client set up for it. */
    suspend fun <T> read(base: OkHttpClient, deadline: Deadline, call: suspend (OkHttpClient, HttpUrl) -> T): T {
        val net = networks.now()
        val plan = planRoute(addresses, net, last)
        if (plan.attempts.isEmpty()) throw ActionException(Failure.NoNetwork)
        return if (plan.race) race(plan.attempts, base, deadline, net, call) else inTurn(plan.attempts, base, deadline, net, action = false, call)
    }

    /** Makes an action through [base]; see the class for when it tries a second address. */
    suspend fun <T> send(base: OkHttpClient, deadline: Deadline, call: suspend (OkHttpClient, HttpUrl) -> T): T {
        val net = networks.now()
        val plan = planRoute(addresses, net, last)
        if (plan.attempts.isEmpty()) throw ActionException(Failure.NoNetwork)
        return inTurn(plan.attempts, base, deadline, net, action = true, call)
    }

    private suspend fun <T> inTurn(
        attempts: List<Attempt>,
        base: OkHttpClient,
        deadline: Deadline,
        net: NetNow,
        action: Boolean,
        call: suspend (OkHttpClient, HttpUrl) -> T,
    ): T {
        var failure: ActionException? = null
        var refused: Pair<Way, ActionException>? = null
        for (attempt in attempts) {
            try {
                return once(attempt, base, deadline, net, action, call).also { remember(attempt.way, net) }
            } catch (e: ActionException) {
                if (answered(e) && (action || attempt.way == Way.OUTSIDE)) throw e.also { remember(attempt.way, net) }
                if (answered(e)) refused = attempt.way to e
                else if (action && !neverLeft(e.failure)) throw e.also { last = LastWay(last?.way, net.key, failed = true) }
                failure = e
            }
        }
        refused?.let { (way, e) -> throw e.also { remember(way, net) } }
        last = LastWay(last?.way, net.key, failed = true)
        throw failure ?: ActionException(Failure.Unreachable)
    }

    // Both at once: the first answer wins and the other is called off; only when neither
    // answers does the read fail, with the failure of the address tried last.
    private suspend fun <T> race(attempts: List<Attempt>, base: OkHttpClient, deadline: Deadline, net: NetNow, call: suspend (OkHttpClient, HttpUrl) -> T): T = coroutineScope {
        val results = Channel<Pair<Attempt, Result<T>>>(attempts.size)
        val tries = attempts.map { attempt ->
            launch {
                val result = try {
                    Result.success(once(attempt, base, deadline, net, action = false, call))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Result.failure(e)
                }
                results.send(attempt to result)
            }
        }
        var failure: Throwable? = null
        var refused: Pair<Way, Throwable>? = null
        repeat(attempts.size) {
            val (attempt, result) = results.receive()
            val error = result.exceptionOrNull()
            val answer = error is ActionException && answered(error)
            if (error == null || (answer && attempt.way == Way.OUTSIDE)) {
                tries.forEach { it.cancel() }
                remember(attempt.way, net)
                return@coroutineScope result.getOrThrow()
            }
            // An error from the home address waits for the outside one, as in [inTurn].
            if (error is ActionException && answered(error)) refused = attempt.way to error
            if (attempt == attempts.last() || failure == null) failure = error
        }
        refused?.let { (way, e) -> throw e.also { remember(way, net) } }
        last = LastWay(last?.way, net.key, failed = true)
        throw failure ?: ActionException(Failure.Unreachable)
    }

    private suspend fun <T> once(
        attempt: Attempt,
        base: OkHttpClient,
        deadline: Deadline,
        net: NetNow,
        action: Boolean,
        call: suspend (OkHttpClient, HttpUrl) -> T,
    ): T {
        // Nothing left of the time: never left, so the next address may still be tried by a read.
        if (deadline.left() <= 0) throw ActionException(Failure.Unreachable)
        val home = attempt.way == Way.HOME
        // A read at home is cut short so the outside address still has time. An action is not:
        // once connected it never moves on, and the server answers only when the lock has
        // finished, which can take several seconds, so it runs on the call's whole time.
        val limit = if (home && !action) deadline.part(homeCall) else deadline
        val client = timed(base, limit, if (home) homeConnect else Long.MAX_VALUE, net.wifi?.binding?.takeIf { attempt.throughWifi })
        return call(client, attempt.base)
    }

    // The server answered, if only with an error or something that could not be read.
    private fun answered(e: ActionException) = e.status != null

    // Answered at all, by success or by an error the server sent: that way works.
    private fun remember(way: Way, net: NetNow) {
        last = LastWay(way, net.key, failed = false)
    }

    companion object {
        /** How long the home address may take to connect before the outside one is tried. */
        const val HOME_CONNECT_MS = 1500L

        /** The longest one read from the home address may take, so the outside one still has time. */
        const val HOME_CALL_MS = 3000L

        // An action tries the next address only when it surely never left: no connection made, or
        // a certificate refused before anything was written. A read tries it after any failure.
        private fun neverLeft(failure: Failure) = failure == Failure.Unreachable || failure == Failure.Untrusted
    }
}
