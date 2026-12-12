package io.github.xerootg.gemstone.automation.webhooks

import io.github.xerootg.gemstone.automation.ActionException
import io.github.xerootg.gemstone.automation.ActionProvider
import io.github.xerootg.gemstone.automation.ActionSource
import io.github.xerootg.gemstone.automation.ActionTime
import io.github.xerootg.gemstone.automation.Deadline
import io.github.xerootg.gemstone.automation.Failure
import io.github.xerootg.gemstone.automation.FireRequest
import io.github.xerootg.gemstone.automation.Fired
import io.github.xerootg.gemstone.automation.Listing
import io.github.xerootg.gemstone.automation.NO_NETWORK
import io.github.xerootg.gemstone.automation.NetNow
import io.github.xerootg.gemstone.automation.Networks
import io.github.xerootg.gemstone.automation.Pinned
import io.github.xerootg.gemstone.automation.Risk
import io.github.xerootg.gemstone.automation.Section
import io.github.xerootg.gemstone.automation.failureOf
import io.github.xerootg.gemstone.automation.failureOfStatus
import io.github.xerootg.gemstone.automation.fireLine
import io.github.xerootg.gemstone.automation.privateAddress
import io.github.xerootg.gemstone.automation.statusWords
import io.github.xerootg.gemstone.automation.timed
import io.github.xerootg.gemstone.sources.fetch
import io.github.xerootg.gemstone.sources.redirectFollowable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import okhttp3.OkHttpClient
import okhttp3.Request

/** One answer as far as firing needs it: the status, and where a redirect points. The body is never read. */
private class Answer(val status: Int, val location: String?)

/**
 * The owner's web hooks as actions. Firing sends the hook's request once through [send], which
 * never retries, and reads only the status of the answer: the body is neither shown nor kept.
 *
 * A redirect is followed only to the same host, on the same port over the same scheme or from
 * plain http on its usual port to https on its usual port, at most a few times, the way a browser follows one: a 307 or 308 repeats the request as it was,
 * any other goes on as a GET without the body. A redirect anywhere else, or from https to plain
 * http, is not followed and the row says so, so a hook's headers never travel anywhere it was
 * not pointed at.
 *
 * A firing ends within [limitMillis] on [time], redirects and all, with a result either way;
 * with no network at all it is not tried, and says so at once. A hook to an address on a private
 * network goes through the joined Wi-Fi network, so it still works while the home's internet is down.
 *
 * It is also the web hooks' [ActionSource]: one section while there are hooks to use, and
 * while the list is still being opened, so the page waits on it rather than saying none.
 */
class WebHookActions(
    private val store: WebHookStore,
    private val send: OkHttpClient,
    private val networks: Networks = Networks.Unknown,
    private val limitMillis: Long = LIMIT_MS,
    private val time: ActionTime = ActionTime.System,
) : ActionProvider, ActionSource {
    override val id = HOOK_PROVIDER

    override val provider: ActionProvider get() = this

    override fun sections(visiting: String?): List<Section> {
        val hooks = store.hooks.value
        return if (hooks == null || (hooks.isNotEmpty() && !store.unreadable.value)) listOf(Section(id, SECTION)) else emptyList()
    }

    override fun pinned(key: String, name: String): Pinned {
        val hooks = store.hooks.value ?: return Pinned.Opens(name, "web hook")
        // Pins stay while the list cannot be read, so they are there again once it can.
        if (store.unreadable.value) return Pinned.Unavailable(name, WebHookStore.UNREADABLE)
        return hooks.firstOrNull { it.id == key }?.action?.let { Pinned.Known(it) } ?: Pinned.Gone
    }

    override val updates: Flow<Any?> = combine(store.hooks, store.unreadable) { hooks, unreadable -> hooks to unreadable }

    override suspend fun actions(): Listing {
        store.load()
        return Listing.Listed(store.hooks.value.orEmpty().map { it.action })
    }

    override suspend fun fire(request: FireRequest): Fired {
        store.load()
        val hook = store.hooks.value?.firstOrNull { it.id == request.action.key } ?: return Fired.Failed(GONE)
        // Made guarded since the tap was decided (a pin on home, say): only a confirmation sends it now.
        if (hook.action.risk == Risk.Guarded && request.action.risk != Risk.Guarded) return Fired.Failed(NOW_GUARDED)
        val first = try {
            requestOf(hook)
        } catch (e: IllegalArgumentException) {
            return Fired.Failed(UNREADABLE)
        }
        val net = networks.now()
        if (!net.any) return Fired.Failed(NO_NETWORK)
        val deadline = Deadline(limitMillis, time)
        var next = first
        repeat(MAX_HOPS + 1) {
            // Out of time before a redirect is followed: the first request went, this one does not.
            if (deadline.left() <= 0) return Fired.Failed(fireLine(Failure.TimedOut, null))
            val answer = try {
                answer(next, deadline, net)
            } catch (e: ActionException) {
                return Fired.Failed(fireLine(e.failure, e.status))
            }
            if (answer.status in 200..299) return Fired.Done("done: ${statusWords(answer.status)}")
            val target = answer.location?.let { next.url.resolve(it) }
            if (answer.status !in REDIRECTS || target == null) return Fired.Failed(fireLine(failureOfStatus(answer.status), answer.status))
            if (!redirectFollowable(next.url, target)) return Fired.Failed(fireLine(Failure.Redirected, answer.status))
            next = if (answer.status == 307 || answer.status == 308) {
                next.newBuilder().url(target).build()
            } else {
                next.newBuilder().url(target).get().removeHeader("Content-Type").build()
            }
        }
        return Fired.Failed(TOO_MANY)
    }

    // A hook on the home network goes through the Wi-Fi, so it still arrives while the home's
    // internet is down and Android sends everything else over mobile data or a VPN.
    private suspend fun answer(request: Request, deadline: Deadline, net: NetNow): Answer = try {
        val binding = net.wifi?.binding?.takeIf { privateAddress(request.url.host) }
        timed(send, deadline, binding = binding).fetch(request) { Answer(it.code, it.header("Location")) }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        throw ActionException(failureOf(e, sent = true))
    }

    companion object {
        const val SECTION = "web hooks"
        const val GONE = "this web hook is no longer saved"
        const val UNREADABLE = "its address or headers cannot be sent: edit it"
        const val TOO_MANY = "redirected too many times"
        const val NOW_GUARDED = "not sent: this web hook is guarded now; open it on the automation page"
        private const val MAX_HOPS = 5

        /** How long a firing may take, every redirect included. */
        const val LIMIT_MS = 7500L
        private val REDIRECTS = setOf(301, 302, 303, 307, 308)
    }
}
