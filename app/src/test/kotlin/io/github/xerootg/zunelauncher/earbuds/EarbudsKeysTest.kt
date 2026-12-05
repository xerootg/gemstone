package io.github.xerootg.zunelauncher.earbuds

import io.github.xerootg.zunelauncher.earbuds.capod.BudSetting
import io.github.xerootg.zunelauncher.sources.KeyValues
import io.github.xerootg.zunelauncher.sources.SecretBox
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec

class EarbudsKeysTest {
    private class MapValues : KeyValues {
        val map = mutableMapOf<String, String>()
        override fun get(key: String) = map[key]
        override fun put(key: String, value: String?) {
            if (value == null) map.remove(key) else map[key] = value
        }
    }

    /** The phone's box seals the same way, AES-GCM under a key that never leaves it; here the key lives in memory. */
    private class GcmBox : SecretBox {
        private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

        override fun seal(plain: String): String {
            val nonce = ByteArray(12).also(SecureRandom()::nextBytes)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, nonce)) }
            return Base64.getEncoder().encodeToString(nonce + cipher.doFinal(plain.toByteArray()))
        }

        override fun open(sealed: String): String? = try {
            val bytes = Base64.getDecoder().decode(sealed)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, bytes, 0, 12)) }
            String(cipher.doFinal(bytes, 12, bytes.size - 12))
        } catch (_: Exception) {
            null
        }
    }

    private val address = "AA:BB:CC:DD:EE:FF"
    private val identity = ByteArray(16) { (0x10 + it).toByte() }
    private val encryption = ByteArray(16) { (0x80 + it).toByte() }

    private fun hex(key: ByteArray) = key.joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }

    @Test
    fun keysComeBackAsSaved() {
        val store = EarbudsKeys(MapValues(), GcmBox())
        store.save(address, identity, encryption)
        val kept = store.keys(address)!!
        assertArrayEquals(identity, kept.identity)
        assertArrayEquals(encryption, kept.encryption)
        assertNull(store.keys("11:22:33:44:55:66"))
    }

    @Test
    fun nothingKeptCanBeReadInPlain() {
        val values = MapValues()
        EarbudsKeys(values, GcmBox()).save(address, identity, encryption)
        val stored = values.map.values.joinToString("\n")
        assertTrue(stored.isNotEmpty())
        for (secret in listOf(hex(identity), hex(encryption), hex(identity).uppercase(), address, String(identity, Charsets.ISO_8859_1))) {
            assertFalse(stored.contains(secret))
        }
        // Not even under a decoding of what is stored.
        val decoded = Base64.getDecoder().decode(stored)
        assertFalse(String(decoded, Charsets.ISO_8859_1).contains(String(identity, Charsets.ISO_8859_1)))
        assertFalse(String(decoded, Charsets.ISO_8859_1).contains(hex(encryption)))
        // Nor do the keys show when printed.
        assertEquals("SetKeys", SetKeys(identity, encryption).toString())
    }

    @Test
    fun aStoreThatCannotBeOpenedReadsAsEmpty() {
        val values = MapValues()
        EarbudsKeys(values, GcmBox()).save(address, identity, encryption)
        // Another box, as after the phone's key store was reset.
        assertNull(EarbudsKeys(values, GcmBox()).keys(address))
    }

    @Test
    fun aKeyNotHandedOverAgainKeepsTheOneBefore() {
        val store = EarbudsKeys(MapValues(), GcmBox())
        store.save(address, identity, encryption)
        store.save(address, null, ByteArray(16) { 1 })
        val kept = store.keys(address)!!
        assertArrayEquals(identity, kept.identity)
        assertArrayEquals(ByteArray(16) { 1 }, kept.encryption)
        // A key of the wrong length is not a key.
        store.save(address, ByteArray(4), null)
        assertArrayEquals(identity, store.keys(address)!!.identity)
    }

    @Test
    fun forgettingDeletesOnlyThatSetsKeys() {
        val values = MapValues()
        val store = EarbudsKeys(values, GcmBox())
        store.save(address, identity, encryption)
        store.save("11:22:33:44:55:66", identity, null)
        store.forget(address)
        assertNull(store.keys(address))
        assertArrayEquals(identity, store.keys("11:22:33:44:55:66")!!.identity)
        store.forget("11:22:33:44:55:66")
        assertTrue(values.map.isEmpty())
    }

    @Test
    fun choicesSentAreKeptSealedBesideTheKeysAndForgottenWithThem() {
        val values = MapValues()
        val store = EarbudsKeys(values, GcmBox())
        val sent = mapOf(BudSetting.ModeCycle to 0x07, BudSetting.AllowOff to 1, BudSetting.AdaptiveStrength to 75)
        store.remember(address, sent)
        assertEquals(sent, store.sent(address))
        // Choices alone are not keys.
        assertNull(store.keys(address))
        store.save(address, identity, encryption)
        assertEquals(sent, store.sent(address))
        assertArrayEquals(identity, store.keys(address)!!.identity)
        // A setting the set reports itself is never kept.
        store.remember(address, sent + (BudSetting.ConversationAwareness to 1))
        assertEquals(sent, store.sent(address))
        val stored = values.map.values.joinToString("\n")
        for (plain in listOf("ModeCycle", address, hex(identity))) assertFalse(stored.contains(plain))
        store.forget(address)
        assertEquals(emptyMap<BudSetting, Int>(), store.sent(address))
        assertTrue(values.map.isEmpty())
    }

    @Test
    fun noChoicesAndNoKeysLeaveNothingBehind() {
        val values = MapValues()
        val store = EarbudsKeys(values, GcmBox())
        store.remember(address, mapOf(BudSetting.ModeCycle to 0x0E))
        store.remember(address, emptyMap())
        assertTrue(values.map.isEmpty())
    }

    @Test
    fun whichKeysAreKeptIsToldApart() {
        assertEquals(KeptKeys.Both, keptKeys(SetKeys(identity, encryption)))
        assertEquals(KeptKeys.Identity, keptKeys(SetKeys(identity, null)))
        assertEquals(KeptKeys.Encryption, keptKeys(SetKeys(null, encryption)))
        assertEquals(KeptKeys.None, keptKeys(null))
    }
}
