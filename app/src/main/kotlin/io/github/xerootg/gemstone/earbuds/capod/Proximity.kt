/*
 * Derived from CAPod (https://github.com/d4rken-org/capod)
 * Copyright (C) Matthias Urhahn (d4rken) and contributors.
 * Licensed under the GNU General Public License, version 3. See third_party/capod/NOTICE.
 * Rewritten and cut down for this project, 2026.
 */
package io.github.xerootg.gemstone.earbuds.capod

/**
 * One part's charge, in whole percent, and whether it is charging, where that is said. From the
 * plain part of a broadcast it steps in tens; from the private part, opened with the set's key, it
 * is to the percent.
 */
data class Battery(val percent: Int, val charging: Boolean?)

/**
 * What one status broadcast says. [model] is null for a model not known, whose batteries are
 * still read the common way and nothing else is guessed. A set of two buds fills [left], [right]
 * and [case], and says for each bud whether it is in the ear where the model tells; a headset
 * fills [headset] and, where it tells, [worn]. A part the broadcast has no reading for is null.
 * [form] is the set's kind where something other than the broadcast itself said it (the direct
 * connection naming its parts), kept so the kind survives when no part has a reading; a decoded
 * broadcast leaves it null.
 */
data class Broadcast(
    val model: EarbudModel?,
    val left: Battery? = null,
    val right: Battery? = null,
    val case: Battery? = null,
    val leftInEar: Boolean? = null,
    val rightInEar: Boolean? = null,
    val headset: Battery? = null,
    val worn: Boolean? = null,
    val form: EarbudModel.Form? = null,
)

/**
 * Reads the status that AirPods and Beats broadcast to every phone nearby: the Apple part of a
 * Bluetooth Low Energy advertisement, a run of messages each with a type and a length. The status
 * is the "proximity pairing" message. Its plain part is read always; its last 16 bytes are
 * encrypted with a key the set hands over only on request, and with that key they give each
 * part's charge to the percent.
 */
object Proximity {
    /** Apple's company identifier, under which the messages are filed in an advertisement. */
    const val APPLE_COMPANY_ID = 0x004C

    /** The status message's type, and the length every genuine set sends it with. */
    const val STATUS_TYPE = 0x07
    const val STATUS_LENGTH = 25

    /** The first byte of every plain status message; other messages of the same type are something else. */
    private const val STATUS_PREFIX = 0x01

    /**
     * The status in [apple], the bytes filed under [APPLE_COMPANY_ID], or null when they carry
     * none or are cut short. With the set's [encryption] key, each part whose private reading
     * makes sense takes it in place of the plain one. Never throws.
     */
    fun decode(apple: ByteArray, encryption: ByteArray? = null): Broadcast? {
        val message = statusMessage(apple) ?: return null
        if (message.size < 9 || message.u(0) != STATUS_PREFIX) return null
        // A set other than a genuine one sends the same layout at another length; it is read as not known.
        val model = if (message.size == STATUS_LENGTH) EarbudModel.forCode((message.u(1) shl 8) or message.u(2)) else null
        val opened = encryption?.let { ProximityKeys.open(message, it) }
        return if (model?.form == EarbudModel.Form.Headset) headset(message, model, opened) else buds(message, model, opened)
    }

    // The first status message among the messages, each a type byte, a length byte and that many bytes.
    private fun statusMessage(apple: ByteArray): ByteArray? {
        var at = 0
        while (at + 2 <= apple.size) {
            val type = apple[at].toInt() and 0xFF
            val length = apple[at + 1].toInt() and 0xFF
            val end = at + 2 + length
            if (end > apple.size) return null
            if (type == STATUS_TYPE) return apple.copyOfRange(at + 2, end)
            at = end
        }
        return null
    }

    // Two buds: their batteries share one byte, a nibble each, and which nibble is whose depends
    // on which bud is sending. The in-ear bits are swapped again when the sender is in the case.
    private fun buds(m: ByteArray, model: EarbudModel?, opened: ByteArray?): Broadcast {
        val status = m.u(3)
        val flags = m.u(5) shr 4
        val flipped = !status.bit(5)
        val senderInCase = status.bit(6)
        val leftNibble = if (flipped) m.u(4) shr 4 else m.u(4) and 0x0F
        val rightNibble = if (flipped) m.u(4) and 0x0F else m.u(4) shr 4
        val swapEars = flipped xor senderInCase
        val ears = model?.earDetection == true
        // The private bytes come in the nibbles' order: the bud with the microphone, the other, the case.
        return Broadcast(
            model = model,
            left = exact(opened, if (flipped) 2 else 1) ?: level(leftNibble)?.let { Battery(it, flags.bit(if (flipped) 1 else 0)) },
            right = exact(opened, if (flipped) 1 else 2) ?: level(rightNibble)?.let { Battery(it, flags.bit(if (flipped) 0 else 1)) },
            case = exact(opened, 3) ?: level(m.u(5) and 0x0F)?.let { Battery(it, flags.bit(2)) },
            leftInEar = if (ears) status.bit(if (swapEars) 3 else 1) else null,
            rightInEar = if (ears) status.bit(if (swapEars) 1 else 3) else null,
        )
    }

    // One headset: its battery is the low nibble, or the private byte when it can be opened. Only
    // the AirPods Max say whether they are charging and worn; the second generation marks being
    // worn in either of two bits. Other headsets give only the level, in either form.
    private fun headset(m: ByteArray, model: EarbudModel, opened: ByteArray?): Broadcast {
        val status = m.u(3)
        val max = model == EarbudModel.AirPodsMax || model == EarbudModel.AirPodsMaxUsbc || model == EarbudModel.AirPodsMax2
        val worn = when (model) {
            EarbudModel.AirPodsMax2 -> status.bit(1) || status.bit(3)
            EarbudModel.AirPodsMax, EarbudModel.AirPodsMaxUsbc -> status.bit(5)
            else -> null
        }
        return Broadcast(
            model = model,
            headset = exact(opened, 1)?.let { if (max) it else it.copy(charging = null) }
                ?: level(m.u(4) and 0x0F)?.let { Battery(it, if (max) (m.u(5) shr 4).bit(0) else null) },
            worn = worn,
        )
    }

    // A private byte: the charge in percent in the low seven bits and charging in the top one. A
    // value above a hundred is no reading (127 is sent just after the case closes).
    private fun exact(opened: ByteArray?, index: Int): Battery? {
        val raw = opened?.getOrNull(index)?.toInt()?.and(0xFF) ?: return null
        val percent = raw and 0x7F
        return if (percent > 100) null else Battery(percent, raw and 0x80 != 0)
    }

    // A nibble of tens of percent: 15 means no reading, and anything above ten is a full battery.
    private fun level(nibble: Int): Int? = when {
        nibble == 15 -> null
        nibble > 10 -> 100
        else -> nibble * 10
    }

    private fun ByteArray.u(index: Int) = this[index].toInt() and 0xFF

    private fun Int.bit(position: Int) = (this shr position) and 1 == 1
}
