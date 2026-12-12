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
        val counts = mapOf(other to AppMail(mapOf("work@example.com" to 2, "inbox" to 3), unnamed = 1))
        val page = view(accounts, counts)
        assertEquals(2, page.count(accounts[0]))
        assertEquals(4, page.unmatched(other))
        assertEquals(6, page.total)
    }

    @Test
    fun anAppWithEveryAccountHiddenLeavesHomesCount() {
        val accounts = listOf(MailAccount("1", gmail, "work", "work@example.com", hidden = true))
        val counts = mapOf(gmail to AppMail(mapOf("work@example.com" to 2), unnamed = 1))
        assertEquals(0, view(accounts, counts).total)
    }
}
