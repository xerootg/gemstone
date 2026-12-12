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

    private fun store(values: KeyValues = MapValues(), ids: KeyValues = MapValues()): MailAccounts {
        var next = 0
        return MailAccounts(values, ids) { "id${next++}" }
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
    fun aMoveStepsOnlyAmongTheAccountsGiven() {
        val mail = store()
        mail.discover(listOf(gmail to "a@example.com", gmail to "b@example.com", gmail to "c@example.com"))
        mail.setHidden("id1", true)
        // With b hidden, c moving up passes it and lands above a: one step on the page.
        mail.move("id2", -1, among = listOf("id0", "id2"))
        assertEquals(listOf("c@example.com", "a@example.com", "b@example.com"), mail.names())
    }

    @Test
    fun theAppsIdsAreKeptApartFromTheAccounts() {
        val values = MapValues()
        val ids = MapValues()
        val mail = store(values, ids)
        mail.add(k9, "home", "personal", accountId = "uuid-1")
        assertTrue(values.map.values.none { "uuid-1" in it })
        assertEquals("uuid-1", store(values, ids).accounts.value.single().accountId)
        mail.remove("id0")
        assertEquals(null, ids.get(MailAccounts.KEY_IDS))
    }

    @Test
    fun anAppsOwnNameForAnAccountNeverReplacesOneTheOwnerChose() {
        val mail = store()
        mail.add(k9, "home mail", "personal")
        mail.setHidden("id0", true)
        mail.add(k9, null, "Personal", accountId = "uuid-1")
        assertEquals(listOf(MailAccount("id0", k9, "home mail", "personal", "uuid-1")), mail.accounts.value)
        mail.add(gmail, null, " sam@example.com ")
        assertEquals("sam@example.com", mail.accounts.value[1].name)
    }

    @Test
    fun appGroupsMoveAndFoldAndAreKeptWithTheSettings() {
        val values = MapValues()
        val mail = store(values)
        val page = listOf(gmail, k9, "ch.protonmail.android")
        mail.moveApp(page, "ch.protonmail.android", -1)
        assertEquals(listOf(gmail, "ch.protonmail.android", k9), appOrder(mail.appOrder.value, page))
        mail.toggleFolded(k9)
        // Read back from the stored settings, as after an import.
        val again = store(values)
        assertEquals(listOf(gmail, "ch.protonmail.android", k9), appOrder(again.appOrder.value, page))
        assertEquals(setOf(k9), again.folded.value)
        again.toggleFolded(k9)
        assertEquals(null, values.get(MailAccounts.KEY_FOLDED))
    }

    @Test
    fun anAppJoiningLaterTakesItsPlaceByDefault() {
        // Thunderbird, after k-9 by default, joins just after it, not at the end.
        assertEquals(listOf(k9, "tb", gmail), appOrder(listOf(k9, gmail), listOf(gmail, k9, "tb")))
        assertEquals(listOf(gmail, k9), appOrder(emptyList(), listOf(gmail, k9)))
        // An app no longer on the page is left out.
        assertEquals(listOf(gmail), appOrder(listOf("gone", gmail), listOf(gmail)))
    }

    @Test
    fun aListThatCannotBeReadReadsAsNone() {
        val values = MapValues().apply { map[MailAccounts.KEY] = "{not a list" }
        assertTrue(store(values).accounts.value.isEmpty())
    }
}
