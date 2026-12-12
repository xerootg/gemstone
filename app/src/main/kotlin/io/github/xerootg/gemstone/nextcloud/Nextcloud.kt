package io.github.xerootg.gemstone.nextcloud

import io.github.xerootg.gemstone.sources.ServerAddress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** The calls signing in makes, apart from how they are sent, so each can be answered when a test chooses. */
interface NextcloudServer {
    suspend fun start(server: HttpUrl): NextcloudLoginFlow.Started

    suspend fun poll(started: NextcloudLoginFlow.Started): NextcloudLoginFlow.Poll

    suspend fun describe(login: NextcloudLogin): Pair<NextcloudUser, NextcloudCapabilities>

    suspend fun deleteAppPassword(login: NextcloudLogin)
}

/** [NextcloudServer] over the network, through [client]. */
class HttpNextcloudServer(private val client: NextcloudClient) : NextcloudServer {
    private val flow = NextcloudLoginFlow(client.calls)

    override suspend fun start(server: HttpUrl) = flow.start(server)

    override suspend fun poll(started: NextcloudLoginFlow.Started) = flow.poll(started)

    override suspend fun describe(login: NextcloudLogin) = client.user(login) to client.capabilities(login)

    override suspend fun deleteAppPassword(login: NextcloudLogin) = client.deleteAppPassword(login)
}

/**
 * The owner's Nextcloud: signing in through the login flow, reading who signed in and the
 * server's version, and signing out, which deletes the app password at the server and here.
 *
 * Everything about the account goes through one state machine, run by one actor: a coroutine in
 * [scope] that takes events one at a time, in the order they came. The owner's taps are events;
 * so is every answer from the server, tagged with the sign-in it was asked for, so an answer for
 * a sign-in no longer current is recognised as such, whenever it arrives. Only the actor changes
 * the machine, the account, the wait kept on disk and the cleanup list; the work between events
 * (calls to the server, the key store) runs beside it and ends by sending an event. The page
 * reads [state], one snapshot made after each event.
 *
 * Apart from the sign-in, the actor keeps a cleanup list ([NextcloudCleanup]) of app passwords
 * still to be deleted at a server: one signed out of, or one granted for a sign-in that is no
 * longer wanted. A grant is never dropped: it is kept as the account when it belongs to the
 * sign-in current, and put on the list otherwise. Each entry is tried when the launcher starts
 * and each time the page opens, until deleted or dismissed by the owner, whatever sign-in is
 * current, and the page shows one the server did not hear.
 *
 * The wait for access runs in [scope], so it carries on while the browser is in front, and is
 * kept in [saved] so it is picked up again after the phone closes the launcher. A wait stopped or
 * replaced is not dropped: it is asked on, silently, until the server lets its token go, so
 * access granted for it after all is collected and deleted. [keep] seals a grant for the account
 * (the key store's work, off the actor). [clock] times the
 * wait while the launcher runs and is not moved by the phone's clock; [wall] dates the wait kept,
 * as it must still mean something after a restart. [client] is what later Nextcloud features call
 * with [NextcloudAccount.login].
 */
class Nextcloud(
    val account: NextcloudAccount,
    private val saved: NextcloudWaiting,
    private val cleanup: NextcloudCleanup,
    val client: NextcloudClient,
    private val scope: CoroutineScope,
    private val clock: () -> Long,
    private val wall: () -> Long,
    private val server: NextcloudServer = HttpNextcloudServer(client),
    private val pause: suspend (Long) -> Unit = { delay(it) },
    private val keep: suspend (NextcloudLogin) -> NextcloudAccount.Sealed = { account.seal(it) },
) {
    /** Where the account stands, for the page. */
    sealed interface Phase {
        /** No account, or one the server turned down; [server] is the last address used, [line] says why it is signed out. */
        data class SignedOut(val server: String? = null, val line: String? = null) : Phase

        /** Asking [server] to start a sign-in. */
        data class Starting(val server: String) : Phase

        /** Waiting for the owner to grant access at [server], on [page] in the browser. */
        data class Waiting(val server: String, val page: String) : Phase {
            /** The wait is over plain http, so the app password will cross unencrypted. */
            val plainHttp: Boolean get() = server.toHttpUrlOrNull()?.isHttps == false
        }

        /** Access was granted at [server]; the app password is being kept. */
        data class Finishing(val server: String) : Phase

        /** Signed in; [displayName] and [version] are blank until the server has been read. */
        data class SignedIn(val server: String, val loginName: String, val displayName: String, val version: String) : Phase
    }

    /** An app password the server did not hear deleted, at [server]; [canRetry] when this phone can still ask again. */
    data class Cleanup(val id: String, val server: String, val canRetry: Boolean)

    /**
     * Everything the page shows: the [phase]; why the last sign-in ended without one ([ended]);
     * one line about the last read of the server ([trouble]); and the [cleanups] owed.
     */
    data class Snapshot(val phase: Phase, val ended: String? = null, val trouble: String? = null, val cleanups: List<Cleanup> = emptyList())

    /** How starting a sign-in went: the page to open, the line why there is none, or dropped as another took its place. */
    sealed interface Start {
        data class Open(val page: String) : Start

        data class Problem(val line: String) : Start

        data object Dropped : Start
    }

    private sealed interface Event {
        class Begin(val typed: String, val reply: CompletableDeferred<Start>) : Event

        data object Stop : Event

        data object DismissEnded : Event

        data object Refresh : Event

        data object SignOut : Event

        class Retry(val id: String) : Event

        class Dismiss(val id: String) : Event

        class StartAnswered(val wait: Long, val answer: Result<NextcloudLoginFlow.Started>, val token: String?) : Event

        class Polled(val wait: Long, val answer: Result<NextcloudLoginFlow.Poll>) : Event

        class TimedOut(val wait: Long) : Event

        class Sealed(val wait: Long, val id: String, val login: NextcloudLogin, val sealed: NextcloudAccount.Sealed?) : Event

        class Unopenable(val kept: NextcloudAccount.Sealed) : Event

        class Read(val kept: NextcloudAccount.Sealed, val answer: Result<Pair<NextcloudUser, NextcloudCapabilities>>) : Event

        class CleanupSealed(val id: String, val sealed: String?) : Event

        /** [gone]: true when deleted (or already gone), false when the server did not hear it, null when it cannot be asked from here. */
        class Revoked(val id: String, val gone: Boolean?) : Event
    }

    /**
     * The sign-in under way, as only the actor sees it; each one has its own [wait] number, and
     * once the server has started it, the [id] it is kept on disk under.
     */
    private sealed interface SignIn {
        data object None : SignIn

        class Starting(val wait: Long, val server: HttpUrl, val typed: String, val reply: CompletableDeferred<Start>) : SignIn

        class Waiting(val wait: Long, val id: String, val started: NextcloudLoginFlow.Started, val poller: Job) : SignIn

        class Finishing(val wait: Long, val id: String, val server: HttpUrl) : SignIn
    }

    /** A wait stopped or replaced, still asked by [poller] until the server lets its token go; kept on disk as [id]. */
    private class Drain(val id: String, val poller: Job, val server: HttpUrl)

    private val events = Channel<Event>(Channel.UNLIMITED)

    // Only ever touched by the actor.
    private var signIn: SignIn = SignIn.None
    private var waits = 0L
    private var lastServer: String? = null
    private var ended: String? = null
    private var trouble: String? = null
    private var owed: List<NextcloudCleanup.Entry> = emptyList()
    private var reading = false

    // Waits stopped or replaced, by wait number, asked silently until their time is up.
    private val drains = HashMap<Long, Drain>()

    // Waits, by wait number, with an ask that went unanswered: a grant may have been lost on the way.
    private val unsure = HashSet<Long>()

    // Waits on disk, by the cleanup entry their grant went to, cleared once that entry holds its app password sealed.
    private val clearing = HashMap<String, String>()

    // App passwords on the cleanup list held in memory: the key store has not sealed them (yet).
    private val held = HashMap<String, NextcloudLogin>()
    private val revoking = HashSet<String>()

    // Cleanup entries whose app password the key store has been asked to seal, once each.
    private val sealing = HashSet<String>()

    private val _state = MutableStateFlow(Snapshot(phaseOf(SignIn.None)))
    val state: StateFlow<Snapshot> = _state

    init {
        scope.launch {
            boot()
            publish()
            for (event in events) {
                handle(event)
                publish()
            }
        }
    }

    /**
     * Starts a sign-in on the server the owner typed and waits, in [scope], for access to be
     * granted; a sign-in already under way is stopped first. Answers once the server has.
     */
    suspend fun startSignIn(typed: String): Start {
        val reply = CompletableDeferred<Start>()
        post(Event.Begin(typed, reply))
        return reply.await()
    }

    /**
     * Stops a sign-in under way. Its wait is still asked, silently, until the server lets its
     * token go, so access granted after all is collected and its app password deleted.
     */
    fun stopSignIn() = post(Event.Stop)

    /** Lets go of why the last sign-in ended, once the owner has moved on (typing a new address). */
    fun dismissEnded() = post(Event.DismissEnded)

    /** Reads who is signed in and the server's version again, and asks again for each deletion owed. For the page opening. */
    fun refresh() = post(Event.Refresh)

    /** Forgets the account here, then deletes its app password at the server, through the cleanup list. */
    fun signOut() = post(Event.SignOut)

    /** Asks the server again to delete the app password of cleanup [id]. */
    fun retryCleanup(id: String) = post(Event.Retry(id))

    /** Lets go of cleanup [id]: the owner removed it by hand, or does not want it removed. */
    fun dismissCleanup(id: String) = post(Event.Dismiss(id))

    private fun post(event: Event) {
        events.trySend(event)
    }

    // What the launcher left: the cleanup list, a sign-out cut off half way, and a wait to pick up.
    private fun boot() {
        owed = cleanup.read()
        // A sign-out puts the app password on the list before forgetting the account; finding
        // both means the launcher was closed between the two, so the sign-out is finished.
        account.sealed()?.let { kept ->
            if (owed.any { it.appPassword == kept.appPassword }) {
                lastServer = kept.server
                account.forget()
            }
        }
        for (found in saved.read()) {
            when (found) {
                is NextcloudWaiting.Found.Resumable -> {
                    val left = found.until - wall()
                    // A wall clock set back can only stretch it; the server keeps it no longer than this.
                    val asked = left.coerceAtMost(NextcloudLoginFlow.LIFETIME_MS)
                    val wait = when {
                        left <= 0 -> null.also { lost(found.id, found.started.server.toString(), found.draining) }
                        // Only one wait is ever current; any other found so is asked as stopped.
                        found.draining -> drain(found.id, found.started, asked)
                        signIn != SignIn.None -> {
                            saved.drain(found.id)
                            drain(found.id, found.started, asked)
                        }
                        else -> follow(found.id, found.started, asked)
                    }
                    // Any wait found again may have had an ask cut off with the launcher, its answer
                    // never seen; it is treated as unsure, as one that went unanswered.
                    if (wait != null) {
                        if (!found.unsure) saved.unsure(found.id)
                        unsure += wait
                    }
                }
                is NextcloudWaiting.Found.Lost -> lost(found.id, found.server, found.draining)
            }
        }
        owed.forEach(::revoke)
    }

    // A wait that cannot be picked up: it may have been granted with no one to collect the app
    // password, stopped or not, so the page says where to remove one.
    private fun lost(id: String, server: String?, draining: Boolean) {
        when {
            // Its grant is kept already, as the account or on the cleanup list: the launcher closed
            // before the wait was let go.
            account.cameFrom(id) || owed.any { it.wait == id } -> {}
            // A sign-in stopped or replaced: a line on the cleanup list names the server and stays until dismissed.
            draining && server != null -> remind(server, id)
            else -> {
                if (!draining) lastServer = server ?: lastServer
                ended = LOST
            }
        }
        saved.clear(id)
    }

    // An app password that may exist at [server] with no copy here: only removing it by hand is left.
    // Tied to wait [id], so a launcher closed before the wait is let go adds no second line.
    private fun remind(server: String, id: String) = write(owed + NextcloudCleanup.Entry("${wall()}-${++waits}", server, "", failed = true, wait = id))

    private fun handle(event: Event) {
        when (event) {
            is Event.Begin -> begin(event)
            Event.Stop -> stop()
            Event.DismissEnded -> ended = null
            Event.Refresh -> {
                read()
                owed.forEach(::revoke)
            }
            Event.SignOut -> {
                stop()
                val kept = account.sealed()
                // On the list before the account goes, so the launcher closing in between loses neither.
                if (kept != null) oblige(kept.server, kept.loginName, kept.appPassword, null)
                lastServer = account.state.value.let { (it as? NextcloudAccount.State.SignedIn)?.server } ?: lastServer
                account.forget()
                trouble = null
            }
            is Event.Retry -> owed.find { it.id == event.id }?.let(::revoke)
            is Event.Dismiss -> drop(event.id)
            is Event.StartAnswered -> started(event)
            is Event.Polled -> polled(event)
            is Event.TimedOut -> {
                val now = signIn
                if (now is SignIn.Waiting && now.wait == event.wait) {
                    signIn = SignIn.None
                    saved.clear(now.id)
                    ended = RAN_OUT
                }
                // A wait stopped and never granted: the server has let its token go, so it is done.
                // One whose ask once went unanswered may have had its app password handed over and
                // lost on the way, so the page keeps a line saying where to remove it by hand.
                drains.remove(event.wait)?.let { drain ->
                    if (event.wait in unsure) remind(drain.server.toString(), drain.id)
                    saved.clear(drain.id)
                }
                unsure.remove(event.wait)
            }
            is Event.Sealed -> sealed(event)
            is Event.Unopenable -> account.dropUnopenable(event.kept)
            is Event.Read -> described(event)
            is Event.CleanupSealed -> {
                owed.find { it.id == event.id }?.let { entry ->
                    if (event.sealed != null && entry.appPassword == null) {
                        write(owed.map { if (it.id == entry.id) it.copy(appPassword = event.sealed) else it })
                        held.remove(entry.id)
                    }
                }
                // Sealed on the list, or the key store cannot seal it: either way the wait is done,
                // and only now is the server asked to delete it.
                clearing.remove(event.id)?.let(saved::clear)
                revoking.remove(event.id)
                owed.find { it.id == event.id }?.let(::revoke)
            }
            is Event.Revoked -> revoked(event)
        }
    }

    private fun begin(event: Event.Begin) {
        stop()
        ended = null
        val url = NextcloudLoginFlow.server(event.typed)
        if (url == null) {
            event.reply.complete(Start.Problem(ServerAddress.BAD_ADDRESS))
            return
        }
        val wait = ++waits
        signIn = SignIn.Starting(wait, url, event.typed, event.reply)
        lastServer = url.toString()
        scope.launch {
            val answer = attempt { server.start(url) }
            // Sealed here, off the actor; kept on disk only by the actor, and only if still current.
            post(Event.StartAnswered(wait, answer, answer.getOrNull()?.let(saved::seal)))
        }
    }

    private fun started(event: Event.StartAnswered) {
        val now = signIn as? SignIn.Starting ?: return
        // A start stopped or replaced was answered Dropped then; the server lets it run out.
        if (now.wait != event.wait) return
        signIn = SignIn.None
        event.answer.fold(
            onSuccess = { started ->
                val id = "${wall()}-${event.wait}"
                saved.save(id, started, event.token, wall() + NextcloudLoginFlow.LIFETIME_MS)
                follow(id, started, NextcloudLoginFlow.LIFETIME_MS)
                now.reply.complete(Start.Open(started.login))
            },
            onFailure = { now.reply.complete(Start.Problem(problemLine(it, now.typed))) },
        )
    }

    /** Waits for [started], kept as [id], to be granted, for up to [left], as the sign-in current; returns its wait number. */
    private fun follow(id: String, started: NextcloudLoginFlow.Started, left: Long): Long {
        val (wait, poller) = ask(started, left)
        signIn = SignIn.Waiting(wait, id, started, poller)
        lastServer = started.server.toString()
        return wait
    }

    /** Asks [started], kept as [id], for up to [left], as a wait stopped or replaced: silently, its grant to be deleted. */
    private fun drain(id: String, started: NextcloudLoginFlow.Started, left: Long): Long {
        val (wait, poller) = ask(started, left)
        drains[wait] = Drain(id, poller, started.server)
        return wait
    }

    /**
     * Asks the server whether [started] was granted every [NextcloudLoginFlow.EVERY_MS], for up
     * to [left], and sends each answer as an event under a new wait number, then that the time
     * is up. An ask, once sent, is never cut off: the server hands the app password over only
     * once, so every answer reaches the actor, which keeps its grant or puts it on the cleanup list.
     */
    private fun ask(started: NextcloudLoginFlow.Started, left: Long): Pair<Long, Job> {
        val wait = ++waits
        val until = clock() + left
        val poller = scope.launch {
            while (clock() < until) {
                // Sent from inside, as leaving NonCancellable in a wait cut off would drop the answer.
                withContext(NonCancellable) { post(Event.Polled(wait, attempt { server.poll(started) })) }
                pause(NextcloudLoginFlow.EVERY_MS)
            }
            post(Event.TimedOut(wait))
        }
        return wait to poller
    }

    private fun polled(event: Event.Polled) {
        val granted = (event.answer.getOrNull() as? NextcloudLoginFlow.Poll.Granted)?.login
        // No network or a server error for a moment is asked through: the owner may be switching
        // networks in the browser. The server may have handed the app password over all the same.
        if (granted == null) {
            if (event.answer.isFailure && unsure.add(event.wait)) {
                val now = signIn
                val id = if (now is SignIn.Waiting && now.wait == event.wait) now.id else drains[event.wait]?.id
                id?.let(saved::unsure)
            }
            return
        }
        unsure.remove(event.wait)
        val now = signIn
        val drain = drains.remove(event.wait)
        when {
            now is SignIn.Waiting && now.wait == event.wait -> {
                now.poller.cancel()
                // Its token is used up: found after a restart, the wait says the app password was lost.
                saved.collected(now.id)
                signIn = SignIn.Finishing(event.wait, now.id, granted.server)
                scope.launch {
                    val sealed = try {
                        keep(granted)
                    } catch (e: Exception) {
                        null
                    }
                    post(Event.Sealed(event.wait, now.id, granted, sealed))
                }
            }
            drain != null -> {
                drain.poller.cancel()
                // Granted for a sign-in stopped or replaced: no one else holds it, so it is deleted.
                // Its token is used up, so the wait is marked collected and stays on disk until the
                // app password is sealed on the cleanup list: the launcher closing before then
                // finds the wait at the next start and says the sign-in was lost.
                saved.collected(drain.id)
                clearing[oblige(granted.server.toString(), granted.loginName, null, granted, drain.id)] = drain.id
            }
            else -> oblige(granted.server.toString(), granted.loginName, null, granted)
        }
    }

    private fun sealed(event: Event.Sealed) {
        val now = signIn
        val current = now is SignIn.Finishing && now.wait == event.wait
        val sealed = event.sealed
        if (current) signIn = SignIn.None
        when {
            current && sealed != null -> {
                // One somehow still kept would be held by no one once replaced, so it is deleted.
                account.sealed()?.let { old -> oblige(old.server, old.loginName, old.appPassword, null) }
                account.save(sealed, event.id)
                ended = null
                trouble = null
                read()
            }
            current -> {
                ended = NOT_SEALED
                oblige(event.login.server.toString(), event.login.loginName, null, event.login, event.id)
            }
            else -> oblige(event.login.server.toString(), event.login.loginName, sealed?.appPassword, event.login.takeIf { sealed == null }, event.id)
        }
        // Cleared only once the grant is kept, as the account or on the cleanup list, so the
        // launcher closing in between still finds the wait and says the app password was lost;
        // by its own id, so a sign-in started since keeps its wait.
        saved.clear(event.id)
    }

    private fun stop() {
        when (val now = signIn) {
            // Not yet started at the server, so nothing can be granted for it; it runs out there.
            is SignIn.Starting -> now.reply.complete(Start.Dropped)
            // Asked on, silently, until the server lets its token go.
            is SignIn.Waiting -> {
                saved.drain(now.id)
                drains[now.wait] = Drain(now.id, now.poller, now.started.server)
            }
            // The grant is being sealed; when it comes, it goes on the cleanup list, and then its
            // wait. Marked stopped on disk, so a launcher closed before then leaves a line naming its server.
            is SignIn.Finishing -> saved.drain(now.id)
            SignIn.None -> {}
        }
        signIn = SignIn.None
    }

    // Reads who is signed in and the server's version, once at a time.
    private fun read() {
        val kept = account.sealed()
        if (kept == null || reading) return
        reading = true
        scope.launch {
            val login = account.login()
            if (login == null) {
                post(Event.Unopenable(kept))
                post(Event.Read(kept, Result.failure(Unopened())))
            } else {
                post(Event.Read(kept, attempt { server.describe(login) }))
            }
        }
    }

    private fun described(event: Event.Read) {
        reading = false
        // A read that ends after a sign-out or a new sign-in says nothing over what that left.
        if (!account.isKept(event.kept)) {
            // The account kept now was skipped while this read ran, so it is read in its turn.
            read()
            return
        }
        trouble = event.answer.fold(
            onSuccess = { (user, capabilities) ->
                account.described(event.kept, user, capabilities)
                null
            },
            onFailure = { e ->
                when ((e as? NextcloudException)?.kind) {
                    // The server deleted it: the page then says to sign in again, with no line left from an earlier read.
                    NextcloudException.Kind.SignedOut -> {
                        account.expire(event.kept)
                        null
                    }
                    NextcloudException.Kind.Offline -> "cannot reach nextcloud just now; what is shown was read before"
                    NextcloudException.Kind.Failed -> "nextcloud answered with an error; what is shown was read before"
                    null -> trouble
                }
            },
        )
    }

    // Puts an app password on the cleanup list, kept on disk at once, and asks the server to delete it.
    private fun oblige(server: String, loginName: String, sealed: String?, plain: NextcloudLogin?, wait: String? = null): String {
        val entry = NextcloudCleanup.Entry("${wall()}-${++waits}", server, loginName, sealed, wait = wait)
        if (plain != null) held[entry.id] = plain
        write(owed + entry)
        revoke(entry)
        return entry.id
    }

    private fun revoke(entry: NextcloudCleanup.Entry) {
        if (!revoking.add(entry.id)) return
        val plain = held[entry.id]
        // Sealed onto the list first, so the launcher closing while the server is asked can still ask it again.
        if (plain != null && entry.appPassword == null && sealing.add(entry.id)) {
            scope.launch { post(Event.CleanupSealed(entry.id, cleanup.seal(plain.appPassword))) }
            return
        }
        scope.launch {
            val login = plain ?: run {
                val url = entry.server.toHttpUrlOrNull()
                val password = entry.appPassword?.let(cleanup::open)
                if (url == null || password == null) null else NextcloudLogin(url, entry.loginName, password)
            }
            val gone = login?.let {
                attempt { server.deleteAppPassword(it) }.fold(
                    onSuccess = { true },
                    // Already gone at the server is as good as deleted.
                    onFailure = { e -> (e as? NextcloudException)?.kind == NextcloudException.Kind.SignedOut },
                )
            }
            post(Event.Revoked(entry.id, gone))
        }
    }

    private fun revoked(event: Event.Revoked) {
        revoking.remove(event.id)
        val entry = owed.find { it.id == event.id } ?: return
        when (event.gone) {
            true -> drop(event.id)
            // The key store can no longer open it: only removing it by hand is left.
            null -> write(owed.map { if (it.id == entry.id) it.copy(appPassword = null, failed = true) else it })
            false -> write(owed.map { if (it.id == entry.id) it.copy(failed = true) else it })
        }
        if (event.gone == null) held.remove(event.id)
    }

    private fun drop(id: String) {
        held.remove(id)
        sealing.remove(id)
        write(owed.filterNot { it.id == id })
    }

    private fun write(next: List<NextcloudCleanup.Entry>) {
        owed = next
        cleanup.write(next)
    }

    private fun publish() {
        _state.value = Snapshot(
            phaseOf(signIn),
            ended,
            trouble,
            owed.filter { it.failed }.map { Cleanup(it.id, it.server, it.appPassword != null || it.id in held) },
        )
    }

    private fun phaseOf(now: SignIn): Phase = when (now) {
        is SignIn.Starting -> Phase.Starting(now.server.toString())
        is SignIn.Waiting -> Phase.Waiting(now.started.server.toString(), now.started.login)
        is SignIn.Finishing -> Phase.Finishing(now.server.toString())
        SignIn.None -> when (val kept = account.state.value) {
            is NextcloudAccount.State.SignedIn -> Phase.SignedIn(kept.server, kept.loginName, kept.displayName, kept.version)
            is NextcloudAccount.State.SignedOut -> Phase.SignedOut(kept.server ?: lastServer, kept.line)
        }
    }

    private class Unopened : Exception("nextcloud: app password cannot be opened")

    companion object {
        // A call's outcome, with a cancelled coroutine still cancelled.
        private inline fun <T> attempt(call: () -> T): Result<T> = try {
            Result.success(call())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }

        private fun problemLine(e: Throwable, typed: String): String = when (e) {
            is NextcloudLoginFlow.NamedElsewhere -> "the server named another address for its sign-in page, ${e.host}: type that address instead"
            is NextcloudLoginFlow.HttpsOnly -> "this server answers only over https: type https:// before the address"
            is NextcloudException -> when (e.kind) {
                NextcloudException.Kind.Offline -> if (ServerAddress.guessedHttps(typed)) ServerAddress.NO_HTTPS else "cannot reach the server: check the address and that the phone is online"
                else -> "that address does not answer as a nextcloud server"
            }
            else -> "that address does not answer as a nextcloud server"
        }

        // An ask cut off after the server granted access uses up the sign-in there and leaves an
        // app password no one holds, so the line says where to remove it.
        const val RAN_OUT = "the sign-in ran out of time before access was granted. start again; if gemstone already shows under devices & sessions in nextcloud's security settings, remove it there."
        const val NOT_SEALED = "this phone's key store could not keep the app password, so it was not kept. try again"
        const val LOST = "the launcher was closed while you were signing in, so that sign-in was lost. sign in again; if gemstone already shows under devices & sessions in nextcloud's security settings, remove it there."

        /** What the page says of a cleanup the server did not hear, at [host]. */
        fun cleanupLine(host: String, canRetry: Boolean): String = if (canRetry) {
            "nextcloud at $host did not hear that an old app password of this phone's should be deleted. it is asked again each time this page opens, or remove the older gemstone under devices & sessions in its security settings."
        } else {
            "this phone can no longer delete an old app password at $host: remove the older gemstone under devices & sessions in nextcloud's security settings."
        }
    }
}
