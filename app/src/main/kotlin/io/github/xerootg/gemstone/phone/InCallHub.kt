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

/** What the keys of the on-call screen turn on the state the screen shows. */
object OnCallRules {
    /** [state] after the key named [what]: hold, mute, speaker or keypad. The answer, the decline and the end live in the hub, where the link is at hand. */
    fun turn(what: String, state: OnCall): OnCall = when (what) {
        "hold" -> state.copy(held = !state.held)
        "mute" -> state.copy(muted = !state.muted)
        "speaker" -> state.copy(speaker = !state.speaker)
        "keypad" -> state.copy(keypad = !state.keypad)
        else -> state
    }
}

/**
 * The one call the phone is in at a time. Telecom hands calls to the service; the screens show
 * what this holds and press their keys on it. A second call arriving while one is on replaces it
 * on the screens (the first is still on the line, on the phone's own screens until it goes); a
 * call going is only taken off when it is the one the screens hold, so a live call is never left
 * with no screen and no keys.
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

    /** [link] went — Telecom said it ended. Only the call itself is taken off the screens. */
    fun gone(link: CallLink) {
        if (this.link === link) {
            this.link = null
            _call.value = null
        }
    }

    /** Everything forgotten; the tests start here. */
    internal fun reset() {
        link = null
        _call.value = null
    }

    /** Telecom said the call is on now: the clock starts. */
    fun connected(now: Long) {
        _call.value = _call.value?.takeIf { it.since == null }?.copy(incoming = false, since = now) ?: _call.value
    }

    /** A key pressed on a call screen: the screens turn at once, and the link is told the same. */
    fun press(what: String, now: Long = System.currentTimeMillis()) {
        val current = _call.value ?: return
        when (what) {
            "answer" -> if (current.incoming) {
                _call.value = current.copy(incoming = false, since = now)
                link?.answer()
            }
            "decline" -> if (current.incoming) {
                link?.decline()
                gone(link!!)
            }
            "end" -> {
                link?.end()
                gone(link!!)
            }
            "hold" -> {
                _call.value = current.copy(held = !current.held)
                link?.hold(!current.held)
            }
            "mute" -> {
                _call.value = current.copy(muted = !current.muted)
                link?.mute(!current.muted)
            }
            "speaker" -> {
                _call.value = current.copy(speaker = !current.speaker)
                link?.speaker(!current.speaker)
            }
            "keypad" -> _call.value = current.copy(keypad = !current.keypad)
        }
    }

    /** A key of the on-call keypad, played into the call as a tone. */
    fun tone(c: Char) = link?.tone(c)
}
