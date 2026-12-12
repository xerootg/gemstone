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

/**
 * The owner's Nextcloud: signing in through the login flow, reading who signed in and the
 * server's version, and signing out, which deletes the app password at the server and here. The
 * wait for the owner to grant access runs in [scope], so it carries on while the browser is in
 * front and the launcher's page may have gone. [client] is what later Nextcloud features call
 * with [NextcloudAccount.login]. Storage and the key store are only touched off the main thread.
 */
class Nextcloud(
    val account: NextcloudAccount,
    val client: NextcloudClient,
    private val scope: CoroutineScope,
    private val clock: () -> Long,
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

    // Held while a wait is stopped or replaced, and while a granted app password is kept, so a
    // sign-in stopped in between is never kept.
    private val turn = Any()

    // Counts sign-ins started, so a sign-out's late answer says nothing once another has begun.
    private val attempts = AtomicInteger()

    /**
     * Starts a sign-in on the server the owner typed and waits, in [scope], for access to be
     * granted. A sign-in already waiting is stopped first. Call on the main thread.
     */
    suspend fun startSignIn(typed: String): Start {
        stopSignIn()
        attempts.incrementAndGet()
        val server = NextcloudLoginFlow.server(typed) ?: return Start.Problem(ServerAddress.BAD_ADDRESS)
        val started = try {
            withContext(Dispatchers.IO) { flow.start(server) }
        } catch (e: NextcloudLoginFlow.NamedElsewhere) {
            return Start.Problem("the server named another address for its sign-in page, ${e.host}: type that address instead")
        } catch (e: NextcloudException) {
            return Start.Problem(
                when (e.kind) {
                    NextcloudException.Kind.Offline -> if (ServerAddress.guessedHttps(typed)) ServerAddress.NO_HTTPS else "cannot reach the server: check the address and that the phone is online"
                    else -> "that address does not answer as a nextcloud server"
                },
            )
        }
        _trouble.value = null
        _signIn.value = SignIn.Waiting(started.login)
        // Started lazily, so it is the one waiting before it can say how it ended; a wait that
        // was stopped meanwhile says nothing over the one that replaced it.
        val job = scope.launch(start = CoroutineStart.LAZY) {
            val me = coroutineContext[Job]
            val outcome = await(started) { waiting === me }
            if (waiting === me) {
                _signIn.value = when (outcome) {
                    Outcome.SignedIn -> SignIn.Idle
                    is Outcome.Problem -> SignIn.Ended(outcome.line)
                }
            }
        }
        synchronized(turn) { waiting = job }
        job.start()
        return Start.Open(started.login)
    }

    /** Stops a sign-in waiting; the server lets it run out on its own. */
    fun stopSignIn() {
        synchronized(turn) {
            waiting?.cancel()
            waiting = null
        }
        _signIn.value = SignIn.Idle
    }

    /** Lets go of why the last sign-in ended, once the owner has moved on (typing a new address). */
    fun dismissEnded() {
        val now = _signIn.value
        if (now is SignIn.Ended) _signIn.compareAndSet(now, SignIn.Idle)
    }

    /**
     * Asks every [NextcloudLoginFlow.EVERY_MS] whether [started] has been granted, until it is or
     * the server's [NextcloudLoginFlow.LIFETIME_MS] is up. No network or a server error for a
     * moment is asked through, as the owner may be switching networks in the browser. Once
     * granted, the app password is sealed at once (the server gives it only once), then the user
     * and the server's version are read. One granted after [current] stops holding (the owner
     * stopped this sign-in or started another) is deleted at the server rather than kept.
     */
    suspend fun await(started: NextcloudLoginFlow.Started, current: () -> Boolean = { true }): Outcome {
        val until = clock() + NextcloudLoginFlow.LIFETIME_MS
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
     * else holds it; if the server does not hear that, the line says where to remove it.
     */
    private suspend fun keep(login: NextcloudLogin, current: () -> Boolean): Outcome.Problem? {
        val kept = try {
            synchronized(turn) { current().also { if (it) account.save(login) } }
        } catch (e: Exception) {
            return revoke(login, NOT_SEALED)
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
     * leaves one line in [trouble] and what was kept before.
     */
    suspend fun refresh() = withContext(Dispatchers.IO) {
        val login = account.login()
        if (login == null) {
            account.dropUnopenable()
            return@withContext
        }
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
        val attempt = attempts.get()
        val login = account.login()
        account.forget()
        _trouble.value = null
        if (login == null) return@withContext
        try {
            client.deleteAppPassword(login)
        } catch (e: NextcloudException) {
            // Already gone at the server is as good as deleted. The deletion can take a while to
            // fail; by then a new sign-in may be under way or done, and the line is not about it.
            val stillSignedOut = attempts.get() == attempt && account.login() == null
            if (e.kind != NextcloudException.Kind.SignedOut && stillSignedOut) _trouble.value = NOT_DELETED
        }
    }

    companion object {
        // An ask cut off after the server granted access uses up the sign-in there and leaves an
        // app password no one holds, so the line says where to remove it.
        const val RAN_OUT = "the sign-in ran out of time before access was granted. start again; if gemstone already shows under devices & sessions in nextcloud's security settings, remove it there."
        const val NOT_SEALED = "this phone's key store could not keep the app password, so it was not kept. try again"
        const val NOT_DELETED = "signed out here, but nextcloud did not answer: remove gemstone under devices & sessions in its security settings"
    }
}
