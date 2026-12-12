package io.github.xerootg.gemstone.sources.gpodder

import io.github.xerootg.gemstone.media.SourceTrouble
import io.github.xerootg.gemstone.nextcloud.NextcloudAccount
import io.github.xerootg.gemstone.nextcloud.NextcloudCalls
import io.github.xerootg.gemstone.sources.KeyValues
import io.github.xerootg.gemstone.sources.feeds.FeedSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Podcast sync through the owner's Nextcloud account, by its gpodder sync app: whether the owner
 * chose it, kept as one plain value beside the sign-ins (it names no server and holds nothing
 * secret), and the sync account it makes while chosen and signed in. Chosen, it is the one sync
 * account in use; a gpodder account kept beside it waits, and takes over again once Nextcloud is
 * no longer chosen or no longer signed in.
 */
class NextcloudPodcasts(private val values: KeyValues, private val account: NextcloudAccount, private val calls: NextcloudCalls) {
    /** The Nextcloud account syncing: its server and the name signed in with. */
    data class Who(val server: HttpUrl, val loginName: String)

    private val _chosen = MutableStateFlow(values.get(KEY) == ON)

    /** Whether the owner chose Nextcloud for podcast sync, signed in or not. */
    val chosen: StateFlow<Boolean> = _chosen

    /** The account to sync with now; null while not chosen or not signed in. */
    val syncing: Flow<Who?> = combine(_chosen, account.state) { on, state -> whoOf(on, state) }.distinctUntilChanged()

    /** The same, as it is at this moment. */
    fun syncingNow(): Who? = whoOf(_chosen.value, account.state.value)

    /**
     * Chooses Nextcloud, once its gpodder sync app has been asked whether it is there. Null when
     * chosen, otherwise the one line saying why not. A server out of reach does not stop it: the
     * app is asked again on every round, the feeds keep every change until it answers, and the
     * sync account's own trouble line says it cannot be reached meanwhile.
     */
    internal suspend fun choose(): String? {
        val state = account.state.value as? NextcloudAccount.State.SignedIn ?: return SIGN_IN_FIRST
        val server = state.server.toHttpUrlOrNull() ?: return SIGN_IN_FIRST
        val probe = client(Who(server, state.loginName), PROBE_DEVICE)
        // Off the main thread: each call opens the sealed app password, which is keystore work.
        val line = withContext(Dispatchers.IO) {
            try {
                // Asking from now brings nothing back, only whether the app answers.
                probe.subscriptions(System.currentTimeMillis() / 1000)
                null
            } catch (e: GpodderException) {
                when {
                    e.trouble == SourceTrouble.Missing -> NO_APP
                    e.trouble == SourceTrouble.WrongSignIn || e.trouble == SourceTrouble.SignedOut -> SIGN_IN_AGAIN
                    e.trouble == SourceTrouble.Unreachable -> null
                    e.trouble == SourceTrouble.Untrusted -> UNTRUSTED
                    else -> NOT_ANSWERING
                }
            }
        }
        if (line != null) return line
        // The answer is about the account asked: chosen only if that is still the one signed in.
        return if (account.whileSignedInAs(state.server, state.loginName) { set(true) }) null else CHANGED
    }

    /** Stops using Nextcloud for podcast sync. */
    internal fun drop() = set(false)

    /** The sync account for [who], keeping [feeds] in step, its episode actions sent as [device]. */
    internal fun source(who: Who, feeds: FeedSource, device: String, warn: (String) -> Unit) =
        GpodderSource(ID, client(who, device), feeds, device, warn)

    private fun client(who: Who, device: String) = NextcloudGpodderClient(calls, who.server, who.loginName, device, account::login)

    private fun set(on: Boolean) {
        values.put(KEY, if (on) ON else null)
        _chosen.value = on
    }

    private fun whoOf(on: Boolean, state: NextcloudAccount.State): Who? {
        if (!on || state !is NextcloudAccount.State.SignedIn) return null
        return state.server.toHttpUrlOrNull()?.let { Who(it, state.loginName) }
    }

    companion object {
        /** The plain value kept while Nextcloud is chosen. */
        const val KEY = "podcasts.sync"
        private const val ON = "nextcloud"

        /** The sync account's name among the sources: never an account id, which always has a hyphen and hex after it. */
        const val ID = "nextcloud"

        // The app keeps no devices, so the probe's name is never seen.
        private const val PROBE_DEVICE = "gemstone"

        const val SIGN_IN_FIRST = "sign in to nextcloud first, in settings under accounts"
        const val SIGN_IN_AGAIN = "nextcloud turned down this phone's app password: sign in again in settings under accounts"
        const val NO_APP = "this nextcloud has no gpodder sync app: an admin can install it from nextcloud's app store"
        const val UNTRUSTED = "nextcloud's certificate is not trusted by this phone"
        const val CHANGED = "the nextcloud account changed while it was being asked: try again"
        const val NOT_ANSWERING = "nextcloud's gpodder sync app answered with an error: try again later"

        /** Said of a gpodder account kept while Nextcloud keeps the podcasts in step. */
        const val GPODDER_WAITS = "waiting while nextcloud keeps podcasts in step"
    }
}
