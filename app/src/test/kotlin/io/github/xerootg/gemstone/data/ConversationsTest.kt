package io.github.xerootg.gemstone.data

import android.app.Application
import android.content.pm.ShortcutInfo
import android.os.PersistableBundle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A conversation is matched to a contact only by the contact's own address, never by a name or a number. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ConversationsTest {
    private fun extras(vararg uris: String?, longLived: Boolean = true) = PersistableBundle().apply {
        putInt("extraPersonCount", uris.size)
        uris.forEachIndexed { i, uri -> putPersistableBundle("extraPerson_${i + 1}", PersistableBundle().apply { putString("name", "Ana"); putString("uri", uri) }) }
        putBoolean("extraLongLived", longLived)
    }

    @Test
    fun onlyTheContactsOwnAddressMatchesIt() {
        assertTrue(Conversations.isContact("content://com.android.contacts/contacts/lookup/ana-key/7", "ana-key", 7))
        assertTrue(Conversations.isContact("content://com.android.contacts/contacts/lookup/ana-key", "ana-key", 99))
        assertTrue(Conversations.isContact("content://com.android.contacts/contacts/7", "ana-key", 7))
        assertFalse(Conversations.isContact("content://com.android.contacts/contacts/lookup/other-key/7", "ana-key", 7))
        assertFalse(Conversations.isContact("content://com.android.contacts/contacts/8", "ana-key", 7))
        assertFalse(Conversations.isContact("tel:+15550100", "ana-key", 7))
        assertFalse(Conversations.isContact("name:Ana", "ana-key", 7))
        assertFalse(Conversations.isContact("content://org.example/contacts/7", "ana-key", 7))
    }

    @Test
    fun thePeopleAreReadFromWhereTheAppKeptThem() {
        val kept = extras("content://com.android.contacts/contacts/lookup/ana-key/7", null)
        assertEquals(listOf("content://com.android.contacts/contacts/lookup/ana-key/7"), Conversations.personUris(kept))
        assertEquals(emptyList<String>(), Conversations.personUris(PersistableBundle()))
        assertEquals(emptyList<String>(), Conversations.personUris(null))
        // A count far beyond what the bundle holds is not taken at its word.
        val inflated = extras("content://com.android.contacts/contacts/7").apply { putInt("extraPersonCount", Int.MAX_VALUE) }
        assertEquals(listOf("content://com.android.contacts/contacts/7"), Conversations.personUris(inflated))
    }

    @Test
    fun aConversationIsToldFromTheAppsOtherShortcuts() {
        assertTrue(Conversations.isConversation(setOf(ShortcutInfo.SHORTCUT_CATEGORY_CONVERSATION), false, null))
        assertTrue(Conversations.isConversation(null, true, null))
        assertTrue(Conversations.isConversation(null, false, extras()))
        assertFalse(Conversations.isConversation(setOf("android.shortcut.share"), false, extras(longLived = false)))
        assertFalse(Conversations.isConversation(null, false, null))
    }
}
