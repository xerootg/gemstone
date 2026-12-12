package io.github.xerootg.gemstone.automation.homeassistant

import io.github.xerootg.gemstone.automation.ActionException
import io.github.xerootg.gemstone.automation.ActionTime
import io.github.xerootg.gemstone.automation.Deadline
import io.github.xerootg.gemstone.automation.Failure
import io.github.xerootg.gemstone.automation.NetNow
import io.github.xerootg.gemstone.automation.Networks
import io.github.xerootg.gemstone.automation.sameWifi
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

/**
 * How the last call went. While it worked, [way] is the address Home Assistant itself answered
 * at. Once it [failed], [way] is the address whose error was reported, when one sent an error,
 * and null when neither answered at all. [network] is the set of networks it was made on.
 */
data class LastWay(val way: Way?, val network: String, val failed: Boolean)

/**
 * What one address said, when it was Home Assistant saying it: a value read and checked to be
 * the answer asked for ([Answer]), or a refusal only Home Assistant gives ([Refusal], such as
 * its own "entity not found"). Anything else that comes back (a proxy's error page, a 502, a 404
 * from some other device at the same address, a body that is not what was asked) is thrown as an
 * [ActionException] instead, and never counts as Home Assistant answering.
 */
internal sealed interface HaReply<out T> {
    class Answer<T>(val value: T) : HaReply<T>

    class Refusal(val error: ActionException) : HaReply<Nothing>
}

/**
 * An address Home Assistant itself just answered at, found by [HaRouter.reach]: the only kind of
 * address an action is sent to. Made only by the router, so an action cannot skip the check.
 */
internal class Reached internal constructor(val attempt: Attempt, internal val net: NetNow)

/**
 * The addresses to try on [net]. With no network at all, none. The home address is tried only
 * while it is set, and while the phone is on one of the home Wi-Fi networks when those are named
 * and their names can be read (when they cannot, it is tried anyway: it fails quickly where it is
 * not). It always goes through the Wi-Fi network when there is one: the home network is only
 * ever reached that way, while the phone's default may be a VPN whose tunnel dies with the
 * home's internet, or mobile data once Android gives up on the Wi-Fi, and Android may still count
 * the Wi-Fi as online for a while after its internet is gone. The outside address always goes
 * the phone's default way.
 */
fun attemptsOn(addresses: HaAddresses, net: NetNow): List<Attempt> {
    if (!net.any) return emptyList()
    val outside = Attempt(Way.OUTSIDE, addresses.outside, throughWifi = false)
    // The same address as outside is still asked through the Wi-Fi when there is one: the
    // phone's default may be a tunnel or mobile data that cannot reach it.
    val home = addresses.home?.takeIf { (it != addresses.outside || net.wifi != null) && homeAllowed(addresses.homeWifi, net) }
        ?.let { Attempt(Way.HOME, it, throughWifi = net.wifi != null) }
    return listOfNotNull(home, outside)
}

// Named home networks limit the home address only when the phone can tell where it is.
private fun homeAllowed(names: List<String>, net: NetNow): Boolean {
    if (names.isEmpty()) return true
    val wifi = net.wifi ?: return false
    val name = wifi.name ?: return true
    return names.any { sameWifi(it, name) }
}

/**
 * Finds which of a server's addresses Home Assistant answers at, for every call to it. One rule,
 * whatever worked before: every address [attemptsOn] allows is asked at once, each on its own
 * connection and its own share of one [Deadline], and only an answer that is surely Home
 * Assistant's ([HaReply]) wins. The first such answer ends the other requests at once (their
 * calls are cancelled, a body still arriving included); an error, a proxy's page or anything
 * else that is not Home Assistant's answer from one address never ends the other, which may be
 * about to answer. [lastWay] changes only on a win, or once every address has failed.
 *
 * A read ([read]) is made this way directly. An action is never raced and never sent twice:
 * [reach] first asks every address the same way who answers, with a request that changes
 * nothing, and [sendTo] then sends the action once, to the address that won. When no address
 * answers as Home Assistant, the action is never sent.
 */
internal class HaRouter(
    val addresses: HaAddresses,
    private val networks: Networks,
    /** The clock every limit on calls to this server runs on. */
    val time: ActionTime,
    private val connectMs: Long = CONNECT_MS,
    /** Told the way of each attempt a race has turned down while it still runs, so a test can hold an answer until then. */
    private val turnedDown: (Way) -> Unit = {},
) {
    private val way = MutableStateFlow<LastWay?>(null)

    /** How the last call went, for the screens to say which address is in use. */
    val lastWay: StateFlow<LastWay?> = way

    /**
     * Makes a read at every address at once through [base], within [deadline]; [call] makes it at
     * one address with a client set up for it, and says whether Home Assistant answered.
     */
    suspend fun <T> read(base: OkHttpClient, deadline: Deadline, call: suspend (OkHttpClient, HttpUrl) -> HaReply<T>): T {
        val net = networks.now()
        return when (val reply = race(attemptsOn(addresses, net), base, deadline, net, call).second) {
            is HaReply.Answer -> reply.value
            is HaReply.Refusal -> throw reply.error
        }
    }

    /**
     * Finds the address an action goes to: [probe] (a request that changes nothing) is made at
     * every address at once through [base], and the first that Home Assistant answers wins. Fails
     * when none does, and then nothing may be sent.
     */
    suspend fun reach(base: OkHttpClient, deadline: Deadline, probe: suspend (OkHttpClient, HttpUrl) -> HaReply<Unit>): Reached {
        val net = networks.now()
        val (attempt, reply) = race(attemptsOn(addresses, net), base, deadline, net, probe)
        if (reply is HaReply.Refusal) throw reply.error
        return Reached(attempt, net)
    }

    /**
     * Sends an action once, through [base], to the address [reached] found, within [deadline]:
     * never to another address and never again, whatever comes back. The server answers a lock's
     * call only once the lock has finished, which can take several seconds, so the call runs on
     * all the time left.
     */
    suspend fun <T> sendTo(reached: Reached, base: OkHttpClient, deadline: Deadline, call: suspend (OkHttpClient, HttpUrl) -> T): T {
        // Nothing left of the time: it never left.
        if (deadline.left() <= 0) throw ActionException(Failure.Unreachable)
        return call(client(reached.attempt, base, deadline, reached.net), reached.attempt.base)
    }

    // Every attempt at once; the first of Home Assistant's own answers wins and ends the rest.
    private suspend fun <T> race(
        attempts: List<Attempt>,
        base: OkHttpClient,
        deadline: Deadline,
        net: NetNow,
        call: suspend (OkHttpClient, HttpUrl) -> HaReply<T>,
    ): Pair<Attempt, HaReply<T>> {
        if (attempts.isEmpty()) throw ActionException(Failure.NoNetwork)
        return coroutineScope {
            val results = Channel<Pair<Attempt, Result<HaReply<T>>>>(attempts.size)
            val tries = attempts.map { attempt ->
                launch {
                    val result = try {
                        // Nothing left of the time: it never left.
                        if (deadline.left() <= 0) throw ActionException(Failure.TimedOut)
                        Result.success(call(client(attempt, base, deadline, net), attempt.base))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Result.failure(e)
                    }
                    results.send(attempt to result)
                }
            }
            val failures = ArrayList<Pair<Attempt, ActionException>>()
            repeat(attempts.size) {
                val (attempt, result) = results.receive()
                val reply = result.getOrNull()
                if (reply != null) {
                    // Cancelling a try cancels its call, so a loser stuck in a body ends now.
                    tries.forEach { it.cancel() }
                    way.value = LastWay(attempt.way, net.key, failed = false)
                    return@coroutineScope attempt to reply
                }
                val error = result.exceptionOrNull()
                failures += attempt to (error as? ActionException ?: ActionException(Failure.Unexpected))
                turnedDown(attempt.way)
            }
            val (failedAt, error) = reported(failures)
            way.value = LastWay(failedAt, net.key, failed = true)
            throw error
        }
    }

    private fun client(attempt: Attempt, base: OkHttpClient, deadline: Deadline, net: NetNow): OkHttpClient =
        timed(base, deadline, connectMs, net.wifi?.binding?.takeIf { attempt.throughWifi })

    companion object {
        /** How long any one address may take to connect. */
        const val CONNECT_MS = 3000L

        /**
         * The failure said when no address answered as Home Assistant, and the address it came
         * from when one sent an error. An error sent back says more than no answer at all, and
         * the outside address's says more than the home one's, which away from home may be some
         * other device. None was Home Assistant's own answer, so none may say a thing is gone:
         * a "not found" from them is only an answer that is not Home Assistant's. A "not found"
         * from the home address says least of all, being what any other device there may send,
         * so even the outside address's failure to answer is said before it.
         */
        internal fun reported(failures: List<Pair<Attempt, ActionException>>): Pair<Way?, ActionException> {
            val (attempt, error) = failures.sortedBy { (attempt, error) ->
                val home = attempt.way != Way.OUTSIDE
                when {
                    home && error.failure == Failure.Gone -> 4
                    error.status != null -> 0
                    else -> 2
                } + (if (home) 1 else 0)
            }.firstOrNull() ?: return null to ActionException(Failure.Unreachable)
            val said = if (error.failure == Failure.Gone) ActionException(Failure.Unexpected, error.status) else error
            return (if (error.status != null) attempt.way else null) to said
        }
    }
}
