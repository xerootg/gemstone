package io.github.xerootg.gemstone.email

import android.app.Application
import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What each app is handed to open an account and to write from one. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class MailIntentsTest {
    private fun account(pkg: String, accountId: String? = null) = MailAccount("a", pkg, "personal", "personal", accountId)

    @Test
    fun k9AndThunderbirdOpenTheAccountTheirShortcutListNamed() {
        for (pkg in listOf("com.fsck.k9", "net.thunderbird.android")) {
            val intent = inboxIntent(account(pkg, "uuid-1"))!!
            assertEquals(MailApp.K9_SHORTCUT_ACTION, intent.action)
            assertEquals(pkg, intent.component?.packageName)
            assertEquals(MailApp.K9_HOME, intent.component?.className)
            assertEquals("uuid-1", intent.getStringExtra(MailApp.K9_HOME_ACCOUNT))
            assertEquals(Intent.FLAG_ACTIVITY_NEW_TASK, intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    @Test
    fun withoutAnIdOrInAnAppThatTakesNoneTheAppIsOpenedInstead() {
        assertNull(inboxIntent(account("com.fsck.k9")))
        assertNull(inboxIntent(account("com.google.android.gm", "uuid-1")))
        assertNull(inboxIntent(account("ch.protonmail.android", "uuid-1")))
    }

    @Test
    fun k9WritesFromTheAccountToTheAddress() {
        val intent = composeIntent("com.fsck.k9", "uuid-1", " ana@example.com ")
        assertEquals(Intent.ACTION_SENDTO, intent.action)
        assertEquals("mailto" to "ana@example.com", intent.data?.scheme to intent.data?.schemeSpecificPart)
        assertEquals(MailApp.K9_COMPOSE, intent.component?.className)
        assertEquals("uuid-1", intent.getStringExtra(MailApp.K9_COMPOSE_ACCOUNT))
    }

    @Test
    fun otherAppsAreHandedTheAddressAloneHeldToThemselves() {
        for (pkg in listOf("com.google.android.gm", "ch.protonmail.android", "org.example.mail")) {
            val intent = composeIntent(pkg, "ignored", "ana@example.com")
            assertEquals(pkg, intent.`package`)
            assertNull(intent.component)
            assertNull(intent.getStringExtra(MailApp.K9_COMPOSE_ACCOUNT))
            assertEquals("mailto" to "ana@example.com", intent.data?.scheme to intent.data?.schemeSpecificPart)
        }
        assertEquals("mailto:", composeIntent("com.google.android.gm", null, null).data.toString())
    }

    @Test
    fun anOlderShortcutListAnswerGivesTheAccountsIdAndName() {
        val shortcut = Intent(MailApp.K9_SHORTCUT_ACTION).putExtra(MailApp.K9_HOME_ACCOUNT, "uuid-1")
        assertEquals("uuid-1" to "personal", legacyShortcutAccount(shortcut, " personal "))
        assertNull(legacyShortcutAccount(Intent(), "personal"))
        assertNull(legacyShortcutAccount(shortcut, " "))
        assertNull(legacyShortcutAccount(null, "personal"))
    }

    @Test
    fun eachRowSaysInOneLineWhatItsAppWillNotDo() {
        assertNull(limitLine(account("com.fsck.k9", "uuid-1"), "k-9 mail", appShortcut = false))
        assertEquals(
            "add it from k-9 mail's shortcut list to open this account and write from it",
            limitLine(account("com.fsck.k9"), "k-9 mail", appShortcut = false),
        )
        assertEquals("opens gmail on its last account, which picks the sender", limitLine(account("com.google.android.gm"), "gmail", appShortcut = false))
        assertEquals("gmail picks the sender when writing", limitLine(account("com.google.android.gm"), "gmail", appShortcut = true))
        assertEquals("opens proton mail on the account it has open, which picks the sender", limitLine(account("ch.protonmail.android"), "proton mail", appShortcut = false))
    }
}
