/*
 * Derived from CAPod (https://github.com/d4rken-org/capod)
 * Copyright (C) Matthias Urhahn (d4rken) and contributors.
 * Licensed under the GNU General Public License, version 3. See third_party/capod/NOTICE.
 * Rewritten and cut down for this project, 2026.
 */
package io.github.xerootg.zunelauncher.earbuds.capod

import android.annotation.SuppressLint
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/**
 * What a set's own keys open in its broadcasts. A set sends from an address that changes every few
 * minutes, made from its identity key so that only those holding the key can tell it is the same
 * set; and the last 16 bytes of its status message are encrypted with its other key and hold each
 * part's charge to the percent. Both use AES on a single block, as Bluetooth fixes them.
 */
object ProximityKeys {
    /** The length of both keys. */
    const val KEY_BYTES = 16

    /**
     * Whether [address] ("5A:16:2B:91:D1:CD", most significant byte first, as Android prints it)
     * was made from [identity]. Some phones hand the bytes over in the opposite order, so that
     * order is tried as well, but only where it has the shape such an address has. Never throws.
     */
    fun resolves(address: String, identity: ByteArray): Boolean {
        if (identity.size != KEY_BYTES) return false
        val octets = octets(address) ?: return false
        return matches(octets, identity) || octets.reversedArray().let { it.randomShaped() && matches(it, identity) }
    }

    /**
     * The 16 private bytes of a status [message] (the bytes after the type and length), opened with
     * [encryption]; null for a message of another length or a key that is not one. Never throws.
     */
    fun open(message: ByteArray, encryption: ByteArray): ByteArray? {
        if (message.size != Proximity.STATUS_LENGTH || encryption.size != KEY_BYTES) return null
        return try {
            aes(Cipher.DECRYPT_MODE, encryption, message.copyOfRange(message.size - KEY_BYTES, message.size))
        } catch (_: Exception) {
            null
        }
    }

    // Six octets as printed, or null for anything else.
    private fun octets(address: String): ByteArray? {
        val parts = address.split(":")
        if (parts.size != 6) return null
        return ByteArray(6) { index ->
            val value = parts[index].takeIf { it.length == 2 }?.toIntOrNull(16) ?: return null
            value.toByte()
        }
    }

    // A random address made from a key is marked by its top two bits, 0 and 1.
    private fun ByteArray.randomShaped() = (this[0].toInt() and 0xC0) == 0x40

    // The first three octets as printed are the random part and the last three its hash under the
    // key: Bluetooth's "ah", the random part padded to a block and encrypted, least significant
    // byte first throughout.
    private fun matches(octets: ByteArray, identity: ByteArray): Boolean = try {
        val address = octets.reversedArray()
        val random = ByteArray(KEY_BYTES).also { address.copyInto(it, 0, 3, 6) }
        val hashed = aes(Cipher.ENCRYPT_MODE, identity.reversedArray(), random.reversedArray()).reversedArray()
        hashed.copyOfRange(0, 3).contentEquals(address.copyOfRange(0, 3))
    } catch (_: Exception) {
        false
    }

    // ECB on one block is the cipher these sets and Bluetooth define; it is not a choice made here.
    // One cipher a thread, made once: this runs for every broadcast heard.
    @SuppressLint("GetInstance")
    private val ciphers = ThreadLocal.withInitial { Cipher.getInstance("AES/ECB/NoPadding") }

    private fun aes(mode: Int, key: ByteArray, block: ByteArray): ByteArray =
        ciphers.get()!!.apply { init(mode, SecretKeySpec(key, "AES")) }.doFinal(block)
}
