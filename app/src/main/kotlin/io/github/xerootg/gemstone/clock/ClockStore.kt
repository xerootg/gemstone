package io.github.xerootg.gemstone.clock

import io.github.xerootg.gemstone.sources.KeyValues
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * What has rung and waits for the owner: an alarm ([alarmId]) or the timer (null), ringing from
 * [since] by the phone's clock, or after a snooze sleeping until [againAt], when it rings again.
 * One waits in front at a time ([ClockStore.waiting]); an alarm sleeping after a snooze that
 * something else overtakes waits behind it ([ClockStore.sleepers]).
 */
@Serializable
data class Waiting(val alarmId: String?, val since: Long, val againAt: Long? = null) {
    /** Whether it is sounding now, rather than sleeping until it rings again. */
    val sounding: Boolean get() = againAt == null

    /** How long it may ring before it counts as missed: ten minutes for an alarm, five for the timer. */
    val limitMs: Long get() = if (alarmId == null) 5 * 60 * 1000L else 10 * 60 * 1000L
}

/** An alarm Android was asked to ring, and the minute it was due. */
@Serializable
data class Planned(val alarmId: String, val at: Long)

/**
 * What the clock keeps. The alarms, the timer and the stopwatch live beside the launcher's other
 * settings, so they go with them in the phone's backup and in an export. What has rung and is
 * waiting for the owner, and what Android was last asked to ring, belong to this phone alone: they
 * stay in a file of their own ([state]) that no backup takes.
 *
 * A value that cannot be read, as one written by a later version in another shape, reads as
 * nothing rather than failing the launcher. For the alarms, which the owner made and cannot make
 * again, [unreadable] then says so and the clock writes nothing over them until the owner
 * chooses to; the timer and the stopwatch are replaced as soon as they change.
 */
class ClockStore(private val settings: KeyValues, private val state: KeyValues) {
    private val json = Json { ignoreUnknownKeys = true }

    private val _unreadable = MutableStateFlow(false)

    /** True while the saved alarms could not be read; see this class. */
    val unreadable: StateFlow<Boolean> = _unreadable

    private val _alarms = MutableStateFlow(readAlarms())
    val alarms: StateFlow<List<Alarm>> = _alarms

    private val _timer = MutableStateFlow(read<Timer>(settings, KEY_TIMER)?.let(TimerRules::tidy) ?: Timer(TimerRules.FIRST_MS))
    val timer: StateFlow<Timer> = _timer

    private val _stopwatch = MutableStateFlow(read<Stopwatch>(settings, KEY_STOPWATCH)?.let(StopwatchRules::tidy) ?: Stopwatch())
    val stopwatch: StateFlow<Stopwatch> = _stopwatch

    private val _waiting = MutableStateFlow(read<Waiting>(state, KEY_WAITING))

    /** What waits for the owner now: ringing, or sleeping after a snooze. Null while nothing does. */
    val waiting: StateFlow<Waiting?> = _waiting

    private val _sleepers = MutableStateFlow(readSleepers())
    val sleepers: StateFlow<List<Waiting>> = _sleepers

    private val _due = MutableStateFlow(readDue())
    val due: StateFlow<List<Planned>> = _due

    /** The alarms read again from what is saved now. */
    fun reload() {
        _unreadable.value = false
        _alarms.value = readAlarms()
    }

    /** Keeps [alarms] in place of those saved; the first save over a list that could not be read replaces it for good. */
    internal fun keep(alarms: List<Alarm>) {
        settings.put(KEY_ALARMS, json.encodeToString(ListSerializer(Alarm.serializer()), alarms))
        _unreadable.value = false
        _alarms.value = alarms
    }

    internal fun keep(timer: Timer) {
        settings.put(KEY_TIMER, json.encodeToString(timer))
        _timer.value = timer
    }

    internal fun keep(stopwatch: Stopwatch) {
        settings.put(KEY_STOPWATCH, json.encodeToString(stopwatch))
        _stopwatch.value = stopwatch
    }

    internal fun waiting(waiting: Waiting?) {
        state.put(KEY_WAITING, waiting?.let { json.encodeToString(it) })
        _waiting.value = waiting
    }

    internal fun sleepers(sleepers: List<Waiting>) {
        state.put(KEY_SLEEPERS, sleepers.takeIf { it.isNotEmpty() }?.let { json.encodeToString(it) })
        _sleepers.value = sleepers
    }

    /** Every alarm Android is asked to ring, the first due first; see [Planned]. */
    internal fun due(due: List<Planned>) {
        state.put(KEY_DUE, due.takeIf { it.isNotEmpty() }?.let { json.encodeToString(it) })
        _due.value = due
    }

    private fun readSleepers(): List<Waiting> = read<List<Waiting>>(state, KEY_SLEEPERS).orEmpty()

    private fun readDue(): List<Planned> = read<List<Planned>>(state, KEY_DUE).orEmpty()

    // Alarms saved twice under one id, as a hand-edited file can hold, read once: the list keys
    // its rows by id, and a repeated key would fail it.
    private fun readAlarms(): List<Alarm> = settings.get(KEY_ALARMS)?.let { saved ->
        try {
            json.decodeFromString(ListSerializer(Alarm.serializer()), saved).map { it.tidy() }.distinctBy { it.id }
        } catch (e: Exception) {
            _unreadable.value = true
            emptyList()
        }
    }.orEmpty()

    /** [key]'s value as [T], or null when there is none or it cannot be read. */
    private inline fun <reified T> read(from: KeyValues, key: String): T? = from.get(key)?.let {
        try {
            json.decodeFromString<T>(it)
        } catch (e: Exception) {
            null
        }
    }

    companion object {
        /** The alarms, the timer and the stopwatch, each kept whole in the launcher's settings. */
        const val KEY_ALARMS = "alarms"
        const val KEY_TIMER = "timer"
        const val KEY_STOPWATCH = "stopwatch"

        /** What waits for the owner and what Android was asked to ring, kept apart from the settings. */
        const val KEY_WAITING = "waiting"
        const val KEY_SLEEPERS = "sleepers"
        const val KEY_DUE = "due"
    }
}
