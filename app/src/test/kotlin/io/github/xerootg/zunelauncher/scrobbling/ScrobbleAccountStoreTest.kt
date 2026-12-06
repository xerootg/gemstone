package io.github.xerootg.zunelauncher.scrobbling

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScrobbleAccountStoreTest {
    /** Counts the writes, as a process could die between any two of them. */
    private class CountingValues : io.github.xerootg.zunelauncher.sources.KeyValues {
        val values = MapValues()
        var writes = 0
        override fun get(key: String) = values.get(key)
        override fun put(key: String, value: String?) {
            writes++
            values.put(key, value)
        }
    }

    private val account = ScrobbleAccount("https://scrobbles.example/", "listener")

    @Test
    fun anAccountIsSavedInOneWrite() {
        val store = CountingValues()
        val settings = ScrobbleSettings(MapValues(), store, FakeBox())
        settings.save(account.address, account.user, "new-token")
        assertEquals(1, store.writes)
        assertTrue(store.values.map.values.none { it.contains("new-token") })
        val again = ScrobbleSettings(MapValues(), store.values, FakeBox())
        assertEquals(account, again.signedIn.value)
        assertEquals("new-token", again.token())
    }

    @Test
    fun aRefusalAndForgettingAreOneWriteEach() {
        val store = CountingValues()
        val settings = ScrobbleSettings(MapValues(), store, FakeBox())
        settings.save(account.address, account.user, "tok")
        settings.refuse(account to "tok")
        assertEquals(2, store.writes)
        assertTrue(ScrobbleSettings(MapValues(), store.values, FakeBox()).refused.value)
        settings.forget()
        assertEquals(3, store.writes)
        assertTrue(store.values.map.isEmpty())
    }

    @Test
    fun anAccountSavedTheOldWayIsReadOnceAndRewrittenAsOne() {
        val old = MapValues().apply {
            put("scrobble.token", FakeBox().seal("old-token"))
            put("scrobble.address", account.address)
            put("scrobble.user", account.user)
            put("scrobble.refused", "on")
        }
        val settings = ScrobbleSettings(MapValues(), old, FakeBox())
        assertEquals(account, settings.signedIn.value)
        assertEquals("old-token", settings.token())
        assertTrue(settings.refused.value)
        assertEquals(setOf("scrobble.account"), old.map.keys)
        // Read again, from the one value alone.
        val again = ScrobbleSettings(MapValues(), old, FakeBox())
        assertEquals(account, again.signedIn.value)
        assertEquals("old-token", again.token())
        assertTrue(again.refused.value)
    }

    @Test
    fun oldValuesLeftByAnInterruptedRewriteDoNotBringAForgottenAccountBack() {
        // The process died after the one value was written but before the old values went.
        val store = MapValues()
        ScrobbleSettings(MapValues(), store, FakeBox()).save(account.address, account.user, "tok")
        store.apply {
            put("scrobble.token", FakeBox().seal("tok"))
            put("scrobble.address", account.address)
            put("scrobble.user", account.user)
        }
        val settings = ScrobbleSettings(MapValues(), store, FakeBox())
        assertEquals(account, settings.signedIn.value)
        assertEquals(setOf("scrobble.account"), store.map.keys)
        settings.forget()
        assertNull(ScrobbleSettings(MapValues(), store, FakeBox()).signedIn.value)
    }

    @Test
    fun anOldAccountWithoutAnAddressGoesToThePublicService() {
        val old = MapValues().apply { put("scrobble.token", FakeBox().seal("tok")) }
        val settings = ScrobbleSettings(MapValues(), old, FakeBox())
        assertEquals(ScrobbleAccount(ScrobbleSettings.DEFAULT_ADDRESS, ""), settings.signedIn.value)
        assertFalse(settings.refused.value)
    }

    @Test
    fun aStoredAccountThatCannotBeReadIsNoAccount() {
        val broken = MapValues().apply { put("scrobble.account", "{not json") }
        val settings = ScrobbleSettings(MapValues(), broken, FakeBox())
        assertNull(settings.signedIn.value)
        assertNull(settings.token())
    }
}
