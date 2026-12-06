package io.github.xerootg.zunelauncher.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PassphraseTest {
    @Test
    fun `the hint follows length and variety`() {
        assertEquals("too short: 2 more characters at least", Passphrase.hint("abcdefghij"))
        assertEquals("too repetitive: use different words", Passphrase.hint("aaaaaaaaaaaaaaaa"))
        assertEquals("fair: another word or two makes it much harder to guess", Passphrase.hint("purple lantern"))
        assertEquals("strong", Passphrase.hint("purple lantern quietly"))
    }

    @Test
    fun `too short or too repetitive is weak, which the hint covers`() {
        assertTrue(Passphrase.weak(""))
        assertTrue(Passphrase.weak("short"))
        assertTrue(Passphrase.weak("abababababababab"))
        assertFalse(Passphrase.weak("purple lantern"))
    }

    @Test
    fun `both must match and be long enough`() {
        assertEquals("the passphrase needs at least 12 characters", Passphrase.problem("short", "short"))
        assertEquals("type the passphrase again below it", Passphrase.problem("purple lantern", ""))
        assertEquals("the two passphrases are not the same", Passphrase.problem("purple lantern", "purple lantren"))
        assertNull(Passphrase.problem("purple lantern", "purple lantern"))
    }
}
