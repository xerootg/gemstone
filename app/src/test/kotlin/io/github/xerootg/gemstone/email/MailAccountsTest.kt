package io.github.xerootg.gemstone.email

import io.github.xerootg.gemstone.sources.KeyValues
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MailAccountsTest {
    private class MapValues : KeyValues {
        val map = HashMap<String, String>()
        override fun get(key: String) = map[key]
        override fun put(key: String, value: String?) {
            if (value == null) map.remove(key) else map[key] = value
        }
    }

    private val gmail = "com.google.android.gm"
    private val k9 = "com.fsck.k9"

    private fun store(values: KeyValues = MapValues()): MailAccounts {
        var next = 0
        return MailAccounts(values) { "id${next++}" }
    }

    private fun MailAccounts.names() = accounts.value.map { it.name }

    @Test
    fun accountsFoundJoinOnceEachInTheOrderFound() {
        val mail = store()
        mail.discover(listOf(gmail to "sam@example.com", k9 to "personal"))
        mail.discover(listOf(gmail to "SAM@example.com", gmail to "work@example.com"))
        assertEquals(listOf("sam@example.com", "personal", "work@example.com"), mail.names())
        assertEquals(MailAccount("id0", gmail, "sam@example.com", "sam@example.com"), mail.accounts.value[0])
    }

    @Test
    fun aRemovedAccountIsNotFoundAgainButCanBeAddedByHand() {
        val values = MapValues()
        val mail = store(values)
        mail.discover(listOf(gmail to "sam@example.com"))
        mail.remove("id0")
        mail.discover(listOf(gmail to "sam@example.com"))
        assertTrue(mail.accounts.value.isEmpty())
        // Remembered across starts too.
        val again = store(values)
        again.discover(listOf(gmail to "sam@example.com"))
        assertTrue(again.accounts.value.isEmpty())
        again.add(gmail, "personal", "sam@example.com")
        assertEquals(listOf("personal"), again.names())
        // Added by hand, it is no longer kept as removed.
        assertEquals(null, values.get(MailAccounts.KEY_REMOVED))
    }

    @Test
    fun addingOneAlreadyFoundNamesItGivesItsIdAndShowsIt() {
        val mail = store()
        mail.discover(listOf(k9 to "Personal"))
        mail.setHidden("id0", true)
        mail.add(k9, "home mail", "personal", accountId = "uuid-1")
        assertEquals(listOf(MailAccount("id0", k9, "home mail", "Personal", "uuid-1")), mail.accounts.value)
    }

    @Test
    fun renameHideAndMoveWithinItsOwnApp() {
        val mail = store()
        mail.discover(listOf(gmail to "a@example.com", k9 to "personal", gmail to "b@example.com"))
        mail.rename("id0", " work ")
        mail.rename("id1", "  ")
        assertEquals(listOf("work", "personal", "b@example.com"), mail.names())
        // b moves above a, past k-9's account, which stays where it was among its own.
        mail.move("id2", -1)
        assertEquals(listOf("b@example.com", "work", "personal"), mail.names())
        mail.move("id2", -1)
        assertEquals(listOf("b@example.com", "work", "personal"), mail.names())
        mail.setHidden("id1", true)
        assertTrue(mail.accounts.value.single { it.id == "id1" }.hidden)
    }

    @Test
    fun aListThatCannotBeReadReadsAsNone() {
        val values = MapValues().apply { map[MailAccounts.KEY] = "{not a list" }
        assertTrue(store(values).accounts.value.isEmpty())
    }
}
