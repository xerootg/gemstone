/*
 * Derived from CAPod (https://github.com/d4rken-org/capod)
 * Copyright (C) Matthias Urhahn (d4rken) and contributors.
 * Licensed under the GNU General Public License, version 3. See third_party/capod/NOTICE.
 * Rewritten and cut down for this project, 2026.
 */
package io.github.xerootg.zunelauncher.earbuds.capod

/** The noise control modes, as a set takes them. */
enum class ListeningMode { Off, NoiseCancelling, Transparency, Adaptive }

/** What the launcher reads from a set over the direct connection; anything else it sends is passed over. */
sealed interface AapEvent {
    /** The set's answer to the opening message: [accepted] when it took the session. */
    data class Opened(val accepted: Boolean) : AapEvent

    /** The set ending the session. */
    data object Closed : AapEvent

    /** The noise control mode the set is in now, sent on opening and after each change. */
    data class Mode(val mode: ListeningMode) : AapEvent

    /** One of the set's other settings and its value in plain terms; see [BudSetting]. */
    data class Setting(val setting: BudSetting, val value: Int) : AapEvent

    /** Whether either bud (or the headset) is in the ear, as the set reports each change. */
    data class Ears(val anyInEar: Boolean) : AapEvent

    /** The model number the set gives for itself; its name and serial, sent alongside, are not read. */
    data class ModelNumber(val number: String) : AapEvent

    /**
     * The set's keys, as it answers [Aap.keyRequest]: the identity key that tells its broadcasts
     * from other sets', and the key that opens their private part. Either may be missing.
     */
    class Keys(val identity: ByteArray?, val encryption: ByteArray?) : AapEvent {
        // Never printed: the keys are secrets.
        override fun toString() = "Keys"
    }
}

/**
 * The messages of Apple's accessory protocol the launcher uses, over an L2CAP channel to the
 * connected set: open the session, ask to be told of changes, turn on the newer sets' features,
 * ask for the set's keys, then read and change its settings. Every frame starts with its type in
 * two little-endian bytes; a message frame then carries its command in bytes 4 and 5 and its
 * payload after.
 */
object Aap {
    /** The channel the sets listen on. */
    const val PSM = 0x1001

    /** Opens the session. */
    val open: ByteArray = bytes(0x00, 0x00, 0x04, 0x00, 0x01, 0x00, 0x02, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00)

    /** Asks to be told whenever a setting, the batteries or the ears change. */
    val notify: List<ByteArray> = listOf(
        bytes(0x04, 0x00, 0x04, 0x00, 0x0F, 0x00, 0xFF, 0xFF, 0xEF, 0xFF),
        bytes(0x04, 0x00, 0x04, 0x00, 0x0F, 0x00, 0xFF, 0xFF, 0xFF, 0xFF),
    )

    /**
     * Turns on the newer sets' further features, adaptive among them; sent after [notify].
     * Older sets pass it over.
     */
    val initExt: ByteArray = bytes(0x04, 0x00, 0x04, 0x00, 0x4D, 0x00, 0xD7, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00)

    /**
     * Asks for the set's keys; sent last in the opening, after [initExt]. A set that will not hand
     * them over does not answer it, and everything else goes on as before.
     */
    val keyRequest: ByteArray = bytes(0x04, 0x00, 0x04, 0x00, COMMAND_KEY_REQUEST, 0x00, 0x05, 0x00)

    /** Everything sent on opening, in order: open, the notification requests, [initExt], then [keyRequest]. */
    val opening: List<ByteArray> = listOf(open) + notify + initExt + keyRequest

    /** Asks the set to change its noise control to [mode]. */
    fun setMode(mode: ListeningMode): ByteArray = messageFrame(COMMAND_CONTROL, LISTEN_MODE, modeWire(mode), 0x00, 0x00, 0x00)

    /** Asks the set to change [setting] to [value], in plain terms. */
    fun set(setting: BudSetting, value: Int): ByteArray = setting.frame(value)

    /** What one frame says, or null for anything not used here, malformed or cut short. Never throws. */
    fun read(frame: ByteArray): AapEvent? {
        if (frame.size < 4) return null
        return when (le16(frame, 0)) {
            TYPE_OPENED -> if (frame.size >= 6) AapEvent.Opened(le16(frame, 4) == 0) else null
            TYPE_CLOSED -> AapEvent.Closed
            TYPE_MESSAGE -> if (frame.size >= 6) message(le16(frame, 4), frame.copyOfRange(6, frame.size)) else null
            else -> null
        }
    }

    private fun message(command: Int, payload: ByteArray): AapEvent? = when (command) {
        COMMAND_CONTROL -> if (payload.size >= 2) control(payload) else null
        // One byte for each bud, the one with the microphone first: 0 in the ear, 1 out, 2 in the case.
        COMMAND_EARS -> if (payload.size >= 2) AapEvent.Ears(payload[0].u() == 0 || payload[1].u() == 0) else null
        COMMAND_INFORMATION -> modelNumber(payload)?.let(AapEvent::ModelNumber)
        COMMAND_KEYS -> keys(payload)
        else -> null
    }

    private fun control(payload: ByteArray): AapEvent? {
        val id = payload[0].toInt() and 0xFF
        if (id == LISTEN_MODE) return modeOf(payload[1].toInt() and 0xFF)?.let(AapEvent::Mode)
        val setting = BudSetting.byId(id) ?: return null
        return setting.read(payload)?.let { AapEvent.Setting(setting, it) }
    }

    // A count, then each key as its type, a byte, its length, a byte, and the key itself. Type 1 is
    // the identity key and type 4 the broadcast key, each 16 bytes; others are passed over.
    private fun keys(payload: ByteArray): AapEvent.Keys? {
        if (payload.isEmpty()) return null
        var identity: ByteArray? = null
        var encryption: ByteArray? = null
        var at = 1
        repeat(payload[0].toInt() and 0xFF) {
            if (at + 4 > payload.size) return@repeat
            val type = payload[at].toInt() and 0xFF
            val length = payload[at + 2].toInt() and 0xFF
            at += 4
            if (at + length > payload.size) {
                at = payload.size
                return@repeat
            }
            val key = payload.copyOfRange(at, at + length)
            at += length
            if (length == KEY_BYTES && type == KEY_IDENTITY) identity = key
            if (length == KEY_BYTES && type == KEY_ENCRYPTION) encryption = key
        }
        return if (identity != null || encryption != null) AapEvent.Keys(identity, encryption) else null
    }

    // The information payload starts with a few binary bytes, then strings each ended by a zero:
    // the set's name, then its model number, then the maker and more. The name may be any text,
    // even one that starts with bytes that look like the binary start, so rather than count
    // fields the model number is found by its shape ("A" and four digits). A name of that shape
    // comes straight before the real one, so of a run of such fields the last is taken: the one
    // followed by a field of another shape. The name itself is not kept.
    private fun modelNumber(payload: ByteArray): String? {
        val fields = mutableListOf<ByteArray>()
        var start = 0
        for (at in 0..payload.size) {
            if (at == payload.size || payload[at].toInt() == 0) {
                fields += payload.copyOfRange(start, at)
                start = at + 1
            }
        }
        val shaped = fields.map { it.size == 5 && ModelNumberShape.matches(String(it, Charsets.US_ASCII)) }
        val index = shaped.indices.firstOrNull { shaped[it] && shaped.getOrNull(it + 1) != true } ?: return null
        return String(fields[index], Charsets.US_ASCII)
    }

    private val ModelNumberShape = Regex("A[0-9]{4}")

    /** A message frame for [command] with [payload]. */
    internal fun messageFrame(command: Int, vararg payload: Int): ByteArray = bytes(0x04, 0x00, 0x04, 0x00, command, 0x00, *payload)

    private fun modeWire(mode: ListeningMode) = when (mode) {
        ListeningMode.Off -> 0x01
        ListeningMode.NoiseCancelling -> 0x02
        ListeningMode.Transparency -> 0x03
        ListeningMode.Adaptive -> 0x04
    }

    private fun modeOf(wire: Int) = ListeningMode.entries.firstOrNull { modeWire(it) == wire }

    private const val TYPE_OPENED = 0x0001
    private const val TYPE_CLOSED = 0x0002
    private const val TYPE_MESSAGE = 0x0004
    private const val COMMAND_EARS = 0x0006
    internal const val COMMAND_CONTROL = 0x0009
    private const val COMMAND_INFORMATION = 0x001D
    private const val COMMAND_KEY_REQUEST = 0x0030
    private const val COMMAND_KEYS = 0x0031
    private const val LISTEN_MODE = 0x0D
    private const val KEY_IDENTITY = 0x01
    private const val KEY_ENCRYPTION = 0x04
    private const val KEY_BYTES = 16

    private fun le16(data: ByteArray, at: Int) = data[at].u() or (data[at + 1].u() shl 8)

    private fun Byte.u() = toInt() and 0xFF

    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }
}
