/*
 * Derived from CAPod (https://github.com/d4rken-org/capod)
 * Copyright (C) Matthias Urhahn (d4rken) and contributors.
 * Licensed under the GNU General Public License, version 3. See third_party/capod/NOTICE.
 * Rewritten and cut down for this project, 2026.
 */
package io.github.xerootg.zunelauncher.earbuds.capod

/**
 * The settings a set keeps itself and takes over the direct connection, besides its noise control
 * mode. Each is sent in a control message as its [id] and one value byte, and the set reports it
 * the same way on opening and after any change. Values are held in plain terms ([wire] and [plain]
 * turn them into the byte and back): a switch is 1 for on and 0 for off, a choice its index, a level
 * its number, and the mode cycle a mask with a bit for each mode.
 */
enum class BudSetting(val id: Int, private val kind: Kind) {
    /** Whether "off" is one of the noise control modes; a switch. */
    AllowOff(0x34, Kind.Switch),

    /** Which modes pressing and holding moves through: off 1, noise cancelling 2, transparency 4, adaptive 8. */
    ModeCycle(0x1A, Kind.Mask),

    /** Noise cancelling while only one bud is in; a switch. */
    OneBudNoiseCancelling(0x1B, Kind.Switch),

    /** How much noise adaptive mode keeps out, 0 to 100 with 100 the most; sent the other way round. */
    AdaptiveStrength(0x2E, Kind.Inverted),

    /** Lowering the volume while the wearer speaks; a switch. */
    ConversationAwareness(0x28, Kind.Switch),

    /** Setting the volume by what is around; a switch. */
    PersonalizedVolume(0x26, Kind.Switch),

    /** How loud the set's own sounds are, 15 to 100. */
    ToneVolume(0x1F, Kind.Tone),

    /** Which bud's microphone is used: automatic 0, always the right 1, always the left 2. */
    Microphone(0x01, Kind.Choice),

    /** How fast two or three presses must come: the default 0, slower 1, slowest 2. */
    PressSpeed(0x17, Kind.Choice),

    /** How long a press and hold takes: the default 0, shorter 1, shortest 2. */
    PressHold(0x18, Kind.Choice),

    /** Swiping the stem for volume; a switch. */
    VolumeSwipe(0x25, Kind.Switch),

    /** How long a volume swipe waits: the default 0, longer 1, longest 2. */
    VolumeSwipeLength(0x23, Kind.Choice),

    /** On a call: 0 is one press to mute and two to hang up, 1 the other way round. */
    CallControls(0x24, Kind.Calls),

    /** Noticing when the wearer falls asleep; a switch. */
    SleepDetection(0x35, Kind.Switch),

    /** Keeping the charge lower to spare the batteries; a switch. */
    ChargeLimit(0x3B, Kind.Switch),
    ;

    private enum class Kind { Switch, Choice, Mask, Inverted, Tone, Calls }

    /**
     * Whether the set takes this only with a bud in the ear; it holds back other changes while it is
     * not worn. The charge limit is changed with the buds in their case.
     */
    val needsEar: Boolean get() = this != ChargeLimit

    /**
     * Whether the set reports this setting's value. Sets take changes to the mode cycle, "off among
     * the modes" and adaptive strength without ever saying how they stand, so for those the last
     * value sent from this phone, or a default, has to stand in.
     */
    val echoed: Boolean get() = this != ModeCycle && this != AllowOff && this != AdaptiveStrength

    /** The message that sets this to [value]. */
    internal fun frame(value: Int): ByteArray = when (kind) {
        // The call controls carry their own layout: a marker byte, then one byte for both presses.
        Kind.Calls -> Aap.messageFrame(Aap.COMMAND_CONTROL, id, 0x20, if (value == 0) CALLS_MUTE_ONCE else CALLS_HANG_UP_ONCE, 0x00, 0x00)
        else -> Aap.messageFrame(Aap.COMMAND_CONTROL, id, wire(value), 0x00, 0x00, 0x00)
    }

    /** The plain value a control [payload] (setting id first) reports, or null for one not understood. */
    internal fun read(payload: ByteArray): Int? {
        val value = payload[1].toInt() and 0xFF
        return when (kind) {
            Kind.Switch -> when (value) {
                0x01 -> 1
                0x02 -> 0
                else -> null
            }
            Kind.Choice -> value.takeIf { it in 0..2 }
            Kind.Mask -> value and 0x0F
            Kind.Inverted -> 100 - value.coerceIn(0, 100)
            Kind.Tone -> value
            Kind.Calls -> calls(payload)
        }
    }

    private fun wire(value: Int): Int = when (kind) {
        Kind.Switch -> if (value != 0) 0x01 else 0x02
        Kind.Choice -> value.coerceIn(0, 2)
        Kind.Mask -> value and 0x0F
        Kind.Inverted -> 100 - value.coerceIn(0, 100)
        Kind.Tone -> value.coerceIn(MIN_TONE, 100)
        Kind.Calls -> error("sent in its own layout")
    }

    // Sets answer in a short form (its marker 0x00 or 0x20, then one byte for both presses), or in
    // an older long form (marker 0x21, then one byte for each press).
    private fun calls(payload: ByteArray): Int? {
        if (payload.size < 4) return null
        val both = payload[2].toInt() and 0xFF
        return when (payload[1].toInt() and 0xFF) {
            0x00, 0x20 -> when (both) {
                CALLS_MUTE_ONCE -> 0
                CALLS_HANG_UP_ONCE -> 1
                else -> null
            }
            0x21 -> when ((payload[2].toInt() and 0xFF) to (payload[3].toInt() and 0xFF)) {
                0x23 to 0x02 -> 0
                0x22 to 0x03 -> 1
                else -> null
            }
            else -> null
        }
    }

    companion object {
        /** The quietest the set's own sounds go. */
        const val MIN_TONE = 15

        /**
         * The mode cycle taken while none has been sent from this phone: noise cancelling,
         * transparency and adaptive, as sets come.
         */
        const val DEFAULT_CYCLE = 0x0E

        /** The mode cycle taken, before off is struck from it, on a set that has no cycle setting. */
        const val DEFAULT_CYCLE_WITH_OFF = 0x0F

        private const val CALLS_MUTE_ONCE = 0x03
        private const val CALLS_HANG_UP_ONCE = 0x02

        /** The setting with control [id], or null for one not used here. */
        fun byId(id: Int): BudSetting? = entries.firstOrNull { it.id == id }

        /** The bit each noise control mode has in [ModeCycle]. */
        fun cycleBit(mode: ListeningMode): Int = when (mode) {
            ListeningMode.Off -> 0x01
            ListeningMode.NoiseCancelling -> 0x02
            ListeningMode.Transparency -> 0x04
            ListeningMode.Adaptive -> 0x08
        }
    }
}
