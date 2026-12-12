package io.github.xerootg.gemstone.nextcloud

import io.github.xerootg.gemstone.sources.ServerAddress
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * The owner's Nextcloud: signing in through the login flow, reading who signed in and the
 * server's version, and signing out, which deletes the app password at the server and here. The
 * wait for the owner to grant access runs in [scope], so it carries on while the browser is in
 * front and the launcher's page may have gone, and is kept in [saved] so it carries on after the
 * phone closes the launcher too. [client] is what later Nextcloud features call with
 * [NextcloudAccount.login]. The key store is only touched off the main thread. [clock] times the
 * wait while the launcher runs and is not moved by the phone's clock; [wall] dates the wait kept,
 * as it must still mean something after a restart.
 */
class Nextcloud(
    val account: NextcloudAccount,
    private val saved: NextcloudWaiting,
    val client: NextcloudClient,
    private val scope: CoroutineScope,
    private val clock: () -> Long,
    private val wall: () -> Long,
    private val pause: suspend (Long) -> Unit = { delay(it) },
) {
    private val flow = NextcloudLoginFlow(client.calls)

    /** A sign-in under way, for the account page. */
    sealed interface SignIn {
        data object Idle : SignIn

        /** Waiting for the owner to grant access on [page] in the browser. */
        data class Waiting(val page: String) : SignIn

        /** The last sign-in ended without one, and why. */
        data class Ended(val line: String) : SignIn
    }

    /** How starting a sign-in went: the page to open in the browser, or the line why there is none. */
    sealed interface Start {
        data class Open(val page: String) : Start

        data class Problem(val line: String) : Start
    }

    /** How a sign-in's wait ended. */
    sealed interface Outcome {
        data object SignedIn : Outcome

        data class Problem(val line: String) : Outcome
    }

    private val _signIn = MutableStateFlow<SignIn>(SignIn.Idle)
    val signIn: StateFlow<SignIn> = _signIn

    /** One line about the last read of the server, or a sign-out the server did not hear; null when all went well. */
    private val _trouble = MutableStateFlow<String?>(null)
    val trouble: StateFlow<String?> = _trouble

    @Volatile
    private var waiting: Job? = null

    // Held while a wait is started, stopped or ends, and while a granted app password is kept, so
    // a sign-in stopped in between is never kept and an old wait never speaks over a new one.
    private val turn = Any()

    // Counts sign-ins started or stopped, so a wait picked up from [saved] never replaces one the
    // owner has started or stopped since.
    private val changes = AtomicInteger()

    // The sign-in being read by [refresh], so a second read of the same one is not sent alongside.
    private val reading = AtomicReference<NextcloudLogin?>()

    /**
     * Starts a sign-in on the server the owner typed and waits, in [scope], for access to be
     * granted. A sign-in already waiting is stopped first. Call on the main thread.
     */
    suspend fun startSignIn(typed: String): Start {
        stopSignIn()
        val server = NextcloudLoginFlow.server(typed) ?: return Start.Problem(ServerAddress.BAD_ADDRESS)
        val started = try {
            withContext(Dispatchers.IO) { flow.start(server).also { saved.save(it, wall() + NextcloudLoginFlow.LIFETIME_MS) } }
        } catch (e: NextcloudLoginFlow.NamedElsewhere) {
            return Start.Problem("the server named another address for its sign-in page, ${e.host}: type that address instead")
        } catch (e: NextcloudLoginFlow.HttpsOnly) {
            return Start.Problem("this server answers only over https: type https:// before the address")
        } catch (e: NextcloudException) {
            return Start.Problem(
                when (e.kind) {
                    NextcloudException.Kind.Offline -> if (ServerAddress.guessedHttps(typed)) ServerAddress.NO_HTTPS else "cannot reach the server: check the address and that the phone is online"
                    else -> "that address does not answer as a nextcloud server"
                },
            )
        }
        _trouble.value = null
        synchronized(turn) { follow(started, NextcloudLoginFlow.LIFETIME_MS) }
        return Start.Open(started.login)
    }

    /**
     * Picks up the sign-in that was waiting when the launcher last ran, if any. One whose time
     * is up, or whose token can no longer be opened, may have been granted with no one to
     * collect the app password, so the page says where to remove it. Call once, at start.
     */
    fun resume() {
        val seen = changes.get()
        scope.launch {
            val found = saved.read() ?: return@launch
            val left = (found as? NextcloudWaiting.Found.Resumable)?.let { it.until - wall() } ?: 0L
            synchronized(turn) {
                if (changes.get() != seen || waiting != null) return@launch
                if (found is NextcloudWaiting.Found.Resumable && left > 0) {
                    // A wall clock set back can only stretch it; the server keeps it no longer than this.
                    follow(found.started, left.coerceAtMost(NextcloudLoginFlow.LIFETIME_MS))
                } else {
                    saved.clear()
                    _signIn.value = SignIn.Ended(LOST)
                }
            }
        }
    }

    /**
     * Waits in [scope], for up to [left], for [started] to be granted, as the sign-in shown.
     * Called holding [turn]. Started lazily, so it is the one waiting before it can say how it
     * ended; a wait stopped meanwhile says nothing over the one that replaced it.
     */
    private fun follow(started: NextcloudLoginFlow.Started, left: Long) {
        val job = scope.launch(start = CoroutineStart.LAZY) {
            val me = coroutineContext[Job]
            val outcome = await(started, left) { waiting === me }
            synchronized(turn) {
                if (waiting !== me) return@launch
                waiting = null
                saved.clear()
                _signIn.value = when (outcome) {
                    Outcome.SignedIn -> SignIn.Idle
                    is Outcome.Problem -> SignIn.Ended(outcome.line)
                }
            }
        }
        waiting = job
        _signIn.value = SignIn.Waiting(started.login)
        job.start()
    }

    /** Stops a sign-in waiting, and forgets it on disk; the server lets it run out on its own. */
    fun stopSignIn() {
        synchronized(turn) {
            changes.incrementAndGet()
            waiting?.cancel()
            waiting = null
            saved.clear()
            _signIn.value = SignIn.Idle
        }
    }

    /** Lets go of why the last sign-in ended, once the owner has moved on (typing a new address). */
    fun dismissEnded() {
        val now = _signIn.value
        if (now is SignIn.Ended) _signIn.compareAndSet(now, SignIn.Idle)
    }

    /**
     * Asks every [NextcloudLoginFlow.EVERY_MS] whether [started] has been granted, until it is or
     * [left] is up (the server's [NextcloudLoginFlow.LIFETIME_MS] for a sign-in just started). No network or a server error for a
     * moment is asked through, as the owner may be switching networks in the browser. Once
     * granted, the app password is sealed at once (the server gives it only once), then the user
     * and the server's version are read. One granted after [current] stops holding (the owner
     * stopped this sign-in or started another) is deleted at the server rather than kept.
     */
    suspend fun await(started: NextcloudLoginFlow.Started, left: Long = NextcloudLoginFlow.LIFETIME_MS, current: () -> Boolean = { true }): Outcome {
        val until = clock() + left
        while (clock() < until) {
            val poll = try {
                flow.poll(started)
            } catch (e: NextcloudException) {
                NextcloudLoginFlow.Poll.Pending
            }
            if (poll is NextcloudLoginFlow.Poll.Granted) {
                val problem = withContext(Dispatchers.IO + NonCancellable) { keep(poll.login, current) }
                if (problem != null) return problem
                refresh()
                return Outcome.SignedIn
            }
            pause(NextcloudLoginFlow.EVERY_MS)
        }
        return Outcome.Problem(RAN_OUT)
    }

    /**
     * Seals and keeps [login] if its sign-in is still [current]; null when kept. One that is no
     * longer wanted, or that the key store fails to seal, is deleted at the server, as no one
     * else holds it; if the server does not hear that, the line says where to remove it. Sealed
     * before taking [turn], so stopping a sign-in on the main thread never waits on the key store.
     */
    private suspend fun keep(login: NextcloudLogin, current: () -> Boolean): Outcome.Problem? {
        val sealed = try {
            account.seal(login)
        } catch (e: Exception) {
            return revoke(login, NOT_SEALED)
        }
        // The wait kept on disk goes with it: its token has been used, so picking it up again could only run out.
        val kept = synchronized(turn) {
            current().also {
                if (it) {
                    account.save(sealed)
                    saved.clear()
                }
            }
        }
        return if (kept) null else revoke(login, "the sign-in was stopped")
    }

    private suspend fun revoke(login: NextcloudLogin, line: String): Outcome.Problem {
        val gone = try {
            client.deleteAppPassword(login)
            true
        } catch (e: NextcloudException) {
            e.kind == NextcloudException.Kind.SignedOut
        }
        return Outcome.Problem(if (gone) line else "$line; remove gemstone under devices & sessions in nextcloud's security settings")
    }

    /**
     * Reads who is signed in and the server's version, and keeps them. A server that turns the
     * app password down has deleted it: the account then waits for a new sign-in. Anything else
     * leaves one line in [trouble] and what was kept before. A read of the same sign-in already
     * under way (the page opening as a sign-in finishes) answers for this one.
     */
    suspend fun refresh() = withContext(Dispatchers.IO) {
        val login = account.login()
        if (login == null) {
            account.dropUnopenable()
            return@withContext
        }
        if (reading.getAndSet(login) == login) return@withContext
        try {
            read(login)
        } finally {
            reading.compareAndSet(login, null)
        }
    }

    private suspend fun read(login: NextcloudLogin) {
        val line = try {
            val user = client.user(login)
            val capabilities = client.capabilities(login)
            account.described(login, user, capabilities)
            null
        } catch (e: NextcloudException) {
            when (e.kind) {
                NextcloudException.Kind.SignedOut -> {
                    // The page then says to sign in again, with no line left from an earlier read.
                    if (account.expire(login)) _trouble.value = null
                    null
                }
                NextcloudException.Kind.Offline -> "cannot reach nextcloud just now; what is shown was read before"
                NextcloudException.Kind.Failed -> "nextcloud answered with an error; what is shown was read before"
            }
        }
        // A read that ends after a sign-out or a new sign-in says nothing over what that left.
        if (account.login() == login) _trouble.value = line
    }

    /**
     * Forgets the account here, then deletes its app password at the server. Seen through to its
     * end even if the page that asked goes. A server that does not hear it leaves a line saying
     * where to remove the app password by hand.
     */
    suspend fun signOut() = withContext(Dispatchers.IO + NonCancellable) {
        stopSignIn()
        val login = account.login()
        account.forget()
        _trouble.value = null
        if (login == null) return@withContext
        try {
            client.deleteAppPassword(login)
        } catch (e: NextcloudException) {
            // Already gone at the server is as good as deleted. The deletion can take a while to
            // fail; by then a new sign-in may be done, and the line would read as about it. One
            // still waiting hides the line until it ends, so the old app password is not forgotten.
            if (e.kind != NextcloudException.Kind.SignedOut && account.login() == null) _trouble.value = NOT_DELETED
        }
    }

    companion object {
        // An ask cut off after the server granted access uses up the sign-in there and leaves an
        // app password no one holds, so the line says where to remove it.
        const val RAN_OUT = "the sign-in ran out of time before access was granted. start again; if gemstone already shows under devices & sessions in nextcloud's security settings, remove it there."
        const val NOT_SEALED = "this phone's key store could not keep the app password, so it was not kept. try again"
        const val LOST = "the launcher was closed while you were signing in, so that sign-in was lost. sign in again; if gemstone already shows under devices & sessions in nextcloud's security settings, remove it there."
        const val NOT_DELETED = "signed out here, but nextcloud did not answer: remove gemstone under devices & sessions in its security settings"
    }
}
