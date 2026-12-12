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
    private val uuidA = "6f1d0c52-8a3e-4b7a-9c1e-2d4f5a6b7c8d"
    private val uuidB = "0b7c2e14-3f5a-4d6e-8a9b-1c2d3e4f5a6b"

    private fun store(values: KeyValues = MapValues(), ids: KeyValues = MapValues()): MailAccounts {
        var next = 0
        return MailAccounts(values, ids) { "id${next++}" }
    }

    private fun MailAccounts.names() = accounts.value.map { it.name }

    @Test
    fun accountsFoundJoinOnceEachInTheOrderFound() {
        val mail = store()
        mail.discover(listOf(FoundAccount(gmail, "sam@example.com"), FoundAccount(k9, "personal")))
        mail.discover(listOf(FoundAccount(gmail, "SAM@example.com"), FoundAccount(gmail, "work@example.com")))
        assertEquals(listOf("sam@example.com", "personal", "work@example.com"), mail.names())
        assertEquals(MailAccount("id0", gmail, "sam@example.com", "sam@example.com"), mail.accounts.value[0])
    }

    @Test
    fun aRemovedAccountIsNotFoundAgainButCanBeAddedByHand() {
        val values = MapValues()
        val mail = store(values)
        mail.discover(listOf(FoundAccount(gmail, "sam@example.com")))
        mail.remove("id0")
        mail.discover(listOf(FoundAccount(gmail, "sam@example.com")))
        assertTrue(mail.accounts.value.isEmpty())
        // Remembered across starts too.
        val again = store(values)
        again.discover(listOf(FoundAccount(gmail, "sam@example.com")))
        assertTrue(again.accounts.value.isEmpty())
        again.add(gmail, "personal", "sam@example.com")
        assertEquals(listOf("personal"), again.names())
        // Added by hand, it is no longer kept as removed.
        assertEquals(null, values.get(MailAccounts.KEY_REMOVED))
    }

    @Test
    fun addingOneAlreadyFoundNamesItGivesItsIdAndShowsIt() {
        val mail = store()
        mail.discover(listOf(FoundAccount(k9, "Personal")))
        mail.setHidden("id0", true)
        mail.add(k9, "home mail", "personal", accountId = "uuid-1")
        assertEquals(listOf(MailAccount("id0", k9, "home mail", "Personal", "uuid-1", accountRef = "uuid-1", named = true)), mail.accounts.value)
    }

    @Test
    fun renameHideAndMoveWithinItsOwnApp() {
        val mail = store()
        mail.discover(listOf(FoundAccount(gmail, "a@example.com"), FoundAccount(k9, "personal"), FoundAccount(gmail, "b@example.com")))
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
        mail.discover(listOf(FoundAccount(gmail, "a@example.com"), FoundAccount(gmail, "b@example.com"), FoundAccount(gmail, "c@example.com")))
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
        assertEquals(listOf(MailAccount("id0", k9, "home mail", "personal", "uuid-1", accountRef = "uuid-1", named = true)), mail.accounts.value)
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
    fun twoK9AccountsSharingANameAreKeptApart() {
        val values = MapValues()
        val ids = MapValues()
        val mail = store(values, ids)
        mail.add(k9, null, "personal", accountId = uuidA)
        mail.add(k9, null, "Personal", accountId = uuidB)
        assertEquals(listOf(uuidA, uuidB), mail.accounts.value.map { it.accountId })
        // Found again by their notifications, neither is added twice nor takes the other's id.
        mail.discover(listOf(FoundAccount(k9, "personal", uuidA), FoundAccount(k9, "personal", uuidB)))
        assertEquals(listOf(uuidA, uuidB), mail.accounts.value.map { it.ref })
        // Kept so across starts.
        assertEquals(listOf(uuidA, uuidB), store(values, ids).accounts.value.map { it.accountId })
    }

    @Test
    fun pickingAnAccountAgainAfterItsRenameKeepsOneRow() {
        val mail = store()
        mail.add(k9, null, "personal", accountId = uuidA)
        mail.add(k9, "work", "office", accountId = uuidB)
        mail.add(k9, null, "home", accountId = uuidA)
        // The app's new name follows where the owner never chose one; the owner's own name stays.
        mail.add(k9, null, "job", accountId = uuidB)
        assertEquals(listOf("home" to "home", "work" to "job"), mail.accounts.value.map { it.name to it.match })
        // Renamed in the app and seen in its notifications, the same.
        mail.discover(listOf(FoundAccount(k9, "house", uuidA)))
        assertEquals(listOf("house", "work"), mail.names())
        assertEquals(2, mail.accounts.value.size)
    }

    @Test
    fun anAccountToldByNameIsTiedToItsIdOnceTheAppNamesIt() {
        val mail = store()
        mail.add(k9, "home mail", "personal")
        assertEquals(null, mail.accounts.value.single().ref)
        mail.discover(listOf(FoundAccount(k9, "Personal", uuidA)))
        val tied = mail.accounts.value.single()
        assertEquals(uuidA, tied.ref)
        // Tied by its notifications, not picked: nothing yet to open it or write from it with.
        assertEquals(null, tied.accountId)
        // Another account of that name is then one more row.
        mail.discover(listOf(FoundAccount(k9, "personal", uuidB)))
        assertEquals(listOf(uuidA, uuidB), mail.accounts.value.map { it.ref })
    }

    @Test
    fun aRemovedK9AccountIsNotFoundAgainByItsId() {
        val values = MapValues()
        val ids = MapValues()
        val mail = store(values, ids)
        mail.discover(listOf(FoundAccount(k9, "personal", uuidA)))
        mail.remove("id0")
        mail.discover(listOf(FoundAccount(k9, "personal", uuidA)))
        assertTrue(mail.accounts.value.isEmpty())
        // Another account of the same name still joins.
        mail.discover(listOf(FoundAccount(k9, "personal", uuidB)))
        assertEquals(listOf(uuidB), mail.accounts.value.map { it.ref })
        // The removed id is kept with the apps' ids, never with the settings.
        assertTrue(values.map.values.none { uuidA in it })
    }

    @Test
    fun accountsKeptByNameAreGivenTheirIdentitiesOnFirstRead() {
        // As an earlier version kept them: by name, with K-9's picked ids beside them.
        val values = MapValues().apply {
            map[MailAccounts.KEY] = """[{"id":"a","pkg":"$k9","name":"home","match":"personal"},""" +
                """{"id":"b","pkg":"$k9","name":"old","match":"old"},""" +
                """{"id":"c","pkg":"$gmail","name":"work","match":"Work@example.com"}]"""
        }
        val ids = MapValues().apply { map[MailAccounts.KEY_IDS] = """{"a":"$uuidA"}""" }
        val mail = store(values, ids)
        assertEquals(listOf(uuidA, null, "work@example.com"), mail.accounts.value.map { it.ref })
        assertTrue(ids.get(MailAccounts.KEY_REFS)!!.contains(uuidA))
        // The one never picked is tied once its app names it, not added again.
        mail.discover(listOf(FoundAccount(k9, "old", uuidB)))
        assertEquals(listOf(uuidA, uuidB, "work@example.com"), mail.accounts.value.map { it.ref })
    }

    @Test
    fun uninstallingAnAppForgetsItsAccountsIds() {
        val ids = MapValues()
        val mail = store(ids = ids)
        mail.add(k9, "home", "personal", accountId = uuidA)
        mail.add(gmail, null, "sam@example.com")
        mail.discover(listOf(FoundAccount(k9, "spare", uuidB)))
        mail.remove("id2")
        mail.forgetApp(k9)
        assertEquals(listOf("home", "sam@example.com"), mail.names())
        assertEquals(listOf(null, null), mail.accounts.value.map { it.accountId })
        assertEquals(listOf(null, "sam@example.com"), mail.accounts.value.map { it.ref })
        assertEquals(null, ids.get(MailAccounts.KEY_IDS))
        assertEquals(null, ids.get(MailAccounts.KEY_REFS))
        assertEquals(null, ids.get(MailAccounts.KEY_REMOVED))
        // Set up again, the app's new id for the account ties to the row by its name.
        mail.discover(listOf(FoundAccount(k9, "personal", "1a2b3c4d-5e6f-4a1b-8c2d-3e4f5a6b7c8d")))
        assertEquals(listOf("home", "sam@example.com"), mail.names())
    }

    @Test
    fun twoSameNameRowsWithoutIdsAreNeverTiedByGuess() {
        // As after an import: two K-9 accounts named alike, neither tied to its id here.
        val values = MapValues().apply {
            map[MailAccounts.KEY] = """[{"id":"a","pkg":"$k9","name":"home","match":"personal"},""" +
                """{"id":"b","pkg":"$k9","name":"work","match":"personal"}]"""
        }
        val mail = store(values)
        // The notifications name one of them: which row it is cannot be told, so neither is tied.
        mail.discover(listOf(FoundAccount(k9, "personal", uuidA)))
        assertEquals(listOf(null, null), mail.accounts.value.map { it.ref })
        assertEquals(listOf("home", "work"), mail.names())
        // Picked from the shortcut list, it is added as its own row rather than tied to either.
        mail.add(k9, null, "personal", accountId = uuidB)
        assertEquals(listOf(null, null, uuidB), mail.accounts.value.map { it.ref })
        assertEquals(listOf(null, null, uuidB), mail.accounts.value.map { it.accountId })
    }

    @Test
    fun aNameTheOwnerChoseSurvivesTheAppTakingTheSameName() {
        val mail = store()
        mail.discover(listOf(FoundAccount(k9, "personal", uuidA)))
        mail.rename("id0", "work")
        // The app renames the account to the very name the owner chose, then on to another.
        mail.discover(listOf(FoundAccount(k9, "work", uuidA)))
        mail.discover(listOf(FoundAccount(k9, "business", uuidA)))
        assertEquals(listOf("work"), mail.names())
        assertEquals("business", mail.accounts.value.single().match)
        // Cleared, the name follows the app's again.
        mail.rename("id0", " ")
        mail.discover(listOf(FoundAccount(k9, "office", uuidA)))
        assertEquals(listOf("office"), mail.names())
    }

    @Test
    fun aListThatCannotBeReadReadsAsNone() {
        val values = MapValues().apply { map[MailAccounts.KEY] = "{not a list" }
        assertTrue(store(values).accounts.value.isEmpty())
    }
}
