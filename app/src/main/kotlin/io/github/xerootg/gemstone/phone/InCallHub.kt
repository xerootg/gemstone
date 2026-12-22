package io.github.xerootg.gemstone.phone

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * What one live call lets the phone do with it. Telecom's own [android.telecom.Call] does the
 * real work; this interface stands in for it, so what each key does can be tested on its own.
 */
interface CallLink {
    /** The number the call is with, as Telecom holds it. */
    val number: String?

    fun answer()

    /** Sends an incoming call away without a word. */
    fun decline()

    /** Lets a call go, as the end key does. */
    fun end()

    fun hold(held: Boolean)

    fun mute(muted: Boolean)

    fun speaker(on: Boolean)

    /** Plays one key of the keypad into the call, for a menu that asks for one. */
    fun tone(c: Char)
}

/**
 * One call the phone is in, as its screen shows it: who it is with, whether it is still waiting
 * to be answered, whether it is on, held, muted or on the speaker, whether the keypad is over it,
 * and when it connected, which the clock on the screen counts from.
 */
data class OnCall(
    val number: String,
    val name: String?,
    val incoming: Boolean,
    val held: Boolean,
    val muted: Boolean,
    val speaker: Boolean,
    val keypad: Boolean,
    val since: Long?,
)

/**
 * What each key of the call screens does to what the screen shows. The phone is optimistic: the
 * key turns the screen at once, and Telecom's own word, arriving after, is what stands.
 */
object OnCallRules {
    /** [state] after the key named [what]: answer, decline, end, hold, mute, speaker or keypad. */
    fun press(what: String, state: OnCall, now: Long): OnCall = when (what) {
        "answer" -> if (state.incoming) state.copy(incoming = false, since = now) else state
        "decline", "end" -> state.copy(incoming = false)
        "hold" -> state.copy(held = !state.held)
        "mute" -> state.copy(muted = !state.muted)
        "speaker" -> state.copy(speaker = !state.speaker)
        "keypad" -> state.copy(keypad = !state.keypad)
        else -> state
    }

    /** Whether the call still stands after the key: an answer goes on, a decline and an end do not. */
    fun stands(what: String, state: OnCall): Boolean = when (what) {
        "decline", "end" -> false
        "answer" -> true
        else -> true
    }
}

/**
 * The one call the phone is in at a time. Telecom hands calls to the service; the screens show
 * what this holds and press their keys on it.
 */
object InCallHub {
    private val _call = MutableStateFlow<OnCall?>(null)

    /** The call on now, or null where there is none. */
    val call: StateFlow<OnCall?> = _call

    internal var link: CallLink? = null

    /** Telecom handed a call over: it is what the screens show until it goes. */
    fun begin(link: CallLink, name: String?, incoming: Boolean) {
        this.link = link
        _call.value = OnCall(
            number = link.number.orEmpty(),
            name = name,
            incoming = incoming,
            held = false,
            muted = false,
            speaker = false,
            keypad = false,
            since = null,
        )
    }

    /** The call went: Telecom said it ended, whoever ended it. */
    fun gone() {
        link = null
        _call.value = null
    }

    /** Telecom said the call is on now: the clock starts. */
    fun connected(now: Long) {
        _call.value = _call.value?.takeIf { it.since == null }?.copy(incoming = false, since = now) ?: _call.value
    }

    /** A key pressed on a call screen: the state turns, and the link is told the same. */
    fun press(what: String, now: Long = System.currentTimeMillis()) {
        val current = _call.value ?: return
        _call.value = OnCallRules.press(what, current, now)
        when (what) {
            "answer" -> if (!current.incoming) Unit else link?.answer()
            "decline" -> if (current.incoming) link?.decline() else Unit
            "end" -> link?.end()
            "hold" -> link?.hold(!current.held)
            "mute" -> link?.mute(!current.muted)
            "speaker" -> link?.speaker(!current.speaker)
        }
    }

    /** A key of the on-call keypad, played into the call as a tone. */
    fun tone(c: Char) = link?.tone(c)
}
