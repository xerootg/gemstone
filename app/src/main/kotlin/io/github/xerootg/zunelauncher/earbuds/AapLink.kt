package io.github.xerootg.zunelauncher.earbuds

import io.github.xerootg.zunelauncher.earbuds.capod.Aap
import io.github.xerootg.zunelauncher.earbuds.capod.AapEvent
import io.github.xerootg.zunelauncher.earbuds.capod.BudSetting
import io.github.xerootg.zunelauncher.earbuds.capod.ListeningMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

/** How long the set has to answer before the connection counts as failed. */
private const val AnswerMs = 10_000L

/** How long a new session waits for the last one to finish closing. */
private const val SettleMs = 2_000L

/** How long after the set first answers its keys may take before they are asked for once more. */
private const val KeyRetryMs = 3_000L

/** What the link hands on as it hears it: the model number the set gives, and its keys. */
interface LinkListener {
    fun onModelNumber(number: String)

    /** The set's keys, either of which may be missing; held by the listener alone, never by the link. */
    fun onKeys(identity: ByteArray?, encryption: ByteArray?)
}

/**
 * The direct connection to the connected set, open only while a screen that needs it is up. On opening it
 * sends what the set expects in order (the session, the notification requests, the extended
 * setup and the request for the set's keys) and then reads the set's settings as it reports them,
 * changing them on request. A set that has not answered the key request [keyRetryMs] after it first
 * answered is asked once more, as a request sent before the set has taken the session may go
 * unheard. Only the listener sees the keys; [log] hears when they were asked for and which came
 * back, and the id of one command not read here, never a key, a frame or the set's address.
 */
class AapLink(
    private val scope: CoroutineScope,
    private val answerMs: Long = AnswerMs,
    private val keyRetryMs: Long = KeyRetryMs,
    private val log: (String) -> Unit = {},
) {
    private val _state = MutableStateFlow<LinkState>(LinkState.Closed)
    val state: StateFlow<LinkState> = _state

    // The current session and its channel, changed together under the lock: a session closed
    // while its channel was being made must find out, close that channel and stop, rather than
    // publish it over a newer session's.
    private val lock = Any()
    private var session: Any? = null
    @Volatile private var channel: AapChannel? = null
    private var job: Job? = null
    // The session last closed, while it may still be letting go of its connection.
    private var closing: Job? = null
    // The current session's writes, in the order asked for, taken by its one writer.
    @Volatile private var queue: Channel<List<ByteArray>>? = null
    // What a session holds when the set first answers.
    @Volatile private var start = LinkState.Open()

    /**
     * Opens a connection through [make] unless one is open or opening; [listener] hears what the set
     * gives. The session starts out with [sent], the values last sent from this phone for the
     * settings the set never reports (see [BudSetting.echoed]).
     */
    fun open(make: () -> AapChannel?, listener: LinkListener, sent: Map<BudSetting, Int> = emptyMap()) {
        if (job?.isActive == true) return
        val mine = Any()
        start = LinkState.Open(settings = sent)
        synchronized(lock) {
            session = mine
            _state.value = LinkState.Opening
        }
        val previous = closing
        closing = null
        job = scope.launch(Dispatchers.IO) {
            // After a rotation or a quick leave and return the last session may still be closing,
            // and a set can refuse a second connection while the first is up; wait for it, briefly.
            if (previous != null && previous.isActive) {
                withTimeoutOrNull(SettleMs) { previous.join() }
            }
            val made = make()
            val writes = Channel<List<ByteArray>>(Channel.UNLIMITED)
            val current = synchronized(lock) {
                (session === mine).also {
                    if (it && made != null) {
                        channel = made
                        queue = writes
                    }
                }
            }
            if (!current) {
                made?.close()
                return@launch
            }
            if (made == null) {
                publish(mine) { LinkState.Failed(LinkFailure.PhoneCannot) }
                return@launch
            }
            // A set that never answers would leave the connect or the first read waiting for
            // ever; closing the channel ends either.
            val watchdog = launch {
                delay(answerMs)
                if (_state.value == LinkState.Opening) fail(mine, made)
            }
            try {
                made.connect()
                for (frame in Aap.opening) made.write(frame)
                log("key request sent")
                val keysHeard = AtomicBoolean(false)
                launch { askKeysAgain(mine, writes, keysHeard) }
                // One writer, after the opening: changes reach the set in the order they were asked for.
                launch {
                    for (frames in writes) {
                        try {
                            for (frame in frames) made.write(frame)
                        } catch (_: IOException) {
                            // The read loop sees the connection go and says so.
                        }
                    }
                }
                val buffer = ByteArray(1024)
                var notedLogged = false
                while (isActive) {
                    val length = made.read(buffer)
                    if (length < 0) break
                    // A frame still arriving on a channel just closed must not move a newer session on.
                    if (channel !== made) break
                    val frame = buffer.copyOf(length)
                    val event = Aap.read(frame)
                    // Once a session is enough to show the set sends it; the bytes stay out of the log.
                    if (event == null && !notedLogged && Aap.commandOf(frame) == Aap.COMMAND_NOTED) {
                        notedLogged = true
                        log("unhandled frame: command 0x%02x".format(Aap.COMMAND_NOTED))
                    }
                    // The set ending the session ends the connection.
                    if (event == AapEvent.Closed) break
                    if (event is AapEvent.Keys) keysHeard.set(true)
                    hear(mine, event, listener)
                    if (_state.value is LinkState.Failed) break
                }
            } catch (_: IOException) {
                // Closed here, by the watchdog or by the set; the state says which.
            } finally {
                writes.close()
                watchdog.cancel()
                publish(mine) { if (it is LinkState.Failed) it else LinkState.Failed(LinkFailure.NoAnswer) }
                made.close()
            }
        }
    }

    // Once the set has first answered, waits [keyRetryMs]; when no keys have come by then, the
    // request goes once more, through the writer so it keeps its place among the changes. The line
    // is logged before the request is queued, as the writer may send it and the reply be logged
    // before this coroutine runs again.
    private suspend fun askKeysAgain(mine: Any, writes: Channel<List<ByteArray>>, keysHeard: AtomicBoolean) {
        val answered = state.first { it !is LinkState.Opening || !isCurrent(mine) }
        if (answered !is LinkState.Open || !isCurrent(mine)) return
        delay(keyRetryMs)
        if (keysHeard.get() || !isCurrent(mine) || state.value !is LinkState.Open) return
        log("no key reply yet, key request sent again")
        // Refused only by a session that has just closed, which asks for nothing more.
        writes.trySend(listOf(Aap.keyRequest))
    }

    /** Closes the connection, if open; the state goes back to closed. */
    fun close() {
        job?.let {
            it.cancel()
            closing = it
        }
        job = null
        val made = synchronized(lock) {
            session = null
            _state.value = LinkState.Closed
            queue?.close()
            queue = null
            channel.also { channel = null }
        }
        made?.close()
    }

    /**
     * Takes [values] as last sent from this phone for the settings the set never reports, where
     * nothing newer is known: read back from the store after the connection began opening.
     */
    fun recall(values: Map<BudSetting, Int>) = synchronized(lock) {
        start = start.copy(settings = values + start.settings)
        (_state.value as? LinkState.Open)?.let { _state.value = it.copy(settings = values + it.settings) }
    }

    /** Drops the values last sent for the settings the set never reports, sending nothing: they were forgotten. */
    fun forgetUnreported() = synchronized(lock) {
        start = start.copy(settings = start.settings.filterKeys { it.echoed })
        (_state.value as? LinkState.Open)?.let { open -> _state.value = open.copy(settings = open.settings.filterKeys { it.echoed }) }
    }

    /** Asks the set to change its noise control; the state follows when the set reports the change. */
    fun setMode(mode: ListeningMode) = send(listOf(Aap.setMode(mode)))

    /**
     * Asks the set to make each of [changes], once each and in order. The page shows the values at
     * once, as a set may take a change without reporting it back; a report from the set always has
     * the last word. Returns whether they were sent.
     */
    fun set(changes: List<Pair<BudSetting, Int>>): Boolean =
        // Shown before the write goes, so a quick report from the set still comes after it.
        send(changes.map { (setting, value) -> Aap.set(setting, value) }) { it.copy(settings = it.settings + changes) }

    // Queues [frames] for the session's writer while the connection is open, first making [shown]
    // the state, all under the lock so a session closing meanwhile gets neither; false when not open.
    private fun send(frames: List<ByteArray>, shown: (LinkState.Open) -> LinkState.Open = { it }): Boolean = synchronized(lock) {
        val open = _state.value as? LinkState.Open ?: return false
        val writes = queue ?: return false
        _state.value = shown(open)
        writes.trySend(frames).isSuccess
    }

    private fun hear(mine: Any, event: AapEvent?, listener: LinkListener) {
        when (event) {
            null, AapEvent.Closed -> Unit
            is AapEvent.Opened -> if (!event.accepted) publish(mine) { LinkState.Failed(LinkFailure.NoAnswer) } else opened(mine) { it }
            is AapEvent.Mode -> opened(mine) { it.copy(mode = event.mode) }
            is AapEvent.Setting -> opened(mine) { it.copy(settings = it.settings + (event.setting to event.value)) }
            is AapEvent.Ears -> opened(mine) { it.copy(anyInEar = event.anyInEar) }
            is AapEvent.ModelNumber -> {
                opened(mine) { it }
                listener.onModelNumber(event.number)
            }
            is AapEvent.Batteries -> opened(mine) { it.copy(batteries = event.over(it.batteries)) }
            is AapEvent.Keys -> {
                opened(mine) { it }
                log("key reply received: identity key ${saidAs(event.identity != null)}, encryption key ${saidAs(event.encryption != null)}")
                if (isCurrent(mine)) listener.onKeys(event.identity, event.encryption)
            }
        }
    }

    // The first answer of any kind means the session is open.
    private fun opened(mine: Any, change: (LinkState.Open) -> LinkState.Open) = publish(mine) { current ->
        when (current) {
            is LinkState.Open -> change(current)
            LinkState.Opening -> change(start)
            else -> current
        }
    }

    private fun isCurrent(mine: Any) = synchronized(lock) { session === mine }

    private fun saidAs(present: Boolean) = if (present) "present" else "missing"

    // Changes the state only while [mine] is still the current session, under the lock that
    // close takes: a session closed a moment ago must not leave its last word on a closed link.
    private fun publish(mine: Any, change: (LinkState) -> LinkState) {
        synchronized(lock) { if (session === mine) _state.update(change) }
    }

    private fun fail(mine: Any, made: AapChannel) {
        publish(mine) { LinkState.Failed(LinkFailure.NoAnswer) }
        made.close()
    }
}
