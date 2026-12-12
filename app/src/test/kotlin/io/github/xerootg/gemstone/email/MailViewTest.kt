package io.github.xerootg.gemstone.email

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** What the page shows of the counts and the apps, worked out without a screen. */
class MailViewTest {
    private val gmail = "com.google.android.gm"

    private fun view(accounts: List<MailAccount>, counts: Map<String, AppMail>) =
        MailView(accounts, counts, installed = emptyMap(), appShortcuts = emptyMap(), access = true, connected = true, known = true)

    @Test
    fun twoMissingAppsOutsideTheKnownOnesAreNamedApart() {
        val page = view(emptyList(), emptyMap())
        assertNotEquals(page.label("org.example.one"), page.label("org.example.two"))
        assertEquals("gmail", page.label(gmail))
    }

    @Test
    fun mailNamingAnAccountNotSavedIsStillCountedForItsApp() {
        val other = "org.example.mail"
        val accounts = listOf(MailAccount("1", other, "work", "work@example.com"))
        val counts = mapOf(other to AppMail(emptyMap(), unnamed = 1, byName = mapOf("work@example.com" to 2, "inbox" to 3)))
        val page = view(accounts, counts)
        assertEquals(2, page.count(accounts[0]))
        assertEquals(4, page.unmatched(other))
        assertEquals(6, page.total)
    }

    @Test
    fun countsAreSummedPerIdentityNotPerName() {
        val k9 = "com.fsck.k9"
        val a = "6f1d0c52-8a3e-4b7a-9c1e-2d4f5a6b7c8d"
        val b = "0b7c2e14-3f5a-4d6e-8a9b-1c2d3e4f5a6b"
        val accounts = listOf(
            MailAccount("1", k9, "personal", "personal", accountRef = a),
            MailAccount("2", k9, "personal", "personal", accountRef = b),
        )
        val counts = mapOf(k9 to AppMail(mapOf(a to 7, b to 7), unnamed = 0, names = mapOf(a to "personal", b to "personal")))
        val page = view(accounts, counts)
        assertEquals(7, page.count(accounts[0]))
        assertEquals(7, page.count(accounts[1]))
        assertEquals(14, page.total)
    }

    @Test
    fun anAccountToldByNameTakesTheMailOfItsNameUntilTiedToItsId() {
        val k9 = "com.fsck.k9"
        val a = "6f1d0c52-8a3e-4b7a-9c1e-2d4f5a6b7c8d"
        val accounts = listOf(MailAccount("1", k9, "home", "personal"))
        val counts = mapOf(k9 to AppMail(mapOf(a to 3), unnamed = 0, byName = mapOf("personal" to 1), names = mapOf(a to "personal")))
        val page = view(accounts, counts)
        assertEquals(4, page.count(accounts[0]))
        assertEquals(0, page.unmatched(k9))
        assertEquals("add it from k-9 mail's shortcut list to open this account and write from it · counted by the name its notifications show", page.limit(accounts[0]))
    }

    @Test
    fun mailTwoSameNameAccountsCouldTakeGoesToNeitherAndStillCounts() {
        val k9 = "com.fsck.k9"
        val a = "6f1d0c52-8a3e-4b7a-9c1e-2d4f5a6b7c8d"
        // Neither row is tied to its id yet, and one is hidden: the mail is not guessed onto either.
        val accounts = listOf(MailAccount("1", k9, "home", "personal", hidden = true), MailAccount("2", k9, "work", "personal"))
        val counts = mapOf(k9 to AppMail(mapOf(a to 3), unnamed = 0, byName = mapOf("personal" to 1), names = mapOf(a to "personal")))
        val page = view(accounts, counts)
        assertEquals(0, page.count(accounts[0]))
        assertEquals(0, page.count(accounts[1]))
        assertEquals(4, page.unmatched(k9))
        assertEquals(4, page.total)
    }

    @Test
    fun anAppsIdIsUsedOnlyWhileTheAppStillOffersIt() {
        val k9 = "com.fsck.k9"
        val a = "6f1d0c52-8a3e-4b7a-9c1e-2d4f5a6b7c8d"
        val accounts = listOf(MailAccount("1", k9, "home", "personal", a, accountRef = a), MailAccount("2", gmail, "work", "work@example.com"))
        assertEquals(a, verified(accounts, mapOf(k9 to setOf(a)))[0].accountId)
        // Set up again, the app no longer has the old id: the row keeps its identity but not the id.
        val stale = verified(accounts, mapOf(k9 to setOf("1a2b3c4d-5e6f-4a1b-8c2d-3e4f5a6b7c8d")))[0]
        assertEquals(null, stale.accountId)
        assertEquals(a, stale.ref)
        assertEquals("add it from k-9 mail's shortcut list to open this account and write from it", view(listOf(stale), emptyMap()).limit(stale))
        assertEquals(listOf("write in k-9 mail · it picks the sender"), writeEntries(listOf(stale)) { "k-9 mail" }.map { it.first })
        // Unknown while the app's shortcuts cannot be asked: not used either.
        assertEquals(null, verified(accounts, null)[0].accountId)
        assertEquals(accounts[1], verified(accounts, null)[1])
    }

    @Test
    fun anAppWithEveryAccountHiddenLeavesHomesCount() {
        val accounts = listOf(MailAccount("1", gmail, "work", "work@example.com", hidden = true))
        val counts = mapOf(gmail to AppMail(mapOf("work@example.com" to 2), unnamed = 1))
        assertEquals(0, view(accounts, counts).total)
    }
}
