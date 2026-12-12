package io.github.xerootg.gemstone.backup

import io.github.xerootg.gemstone.email.FoundAccount
import io.github.xerootg.gemstone.email.MailAccount
import io.github.xerootg.gemstone.email.MailAccounts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MailBackupTest {
    private val passphrase = "correct horse".toCharArray()

    @Test
    fun theAccountsTheirNamesOrderGroupsAndWhatWasRemovedComeAcrossButNotTheAppsIds() {
        val old = Install("io.github.xerootg.gemstone")
        var next = 0
        MailAccounts(old.settings, old.mailIds) { "id${next++}" }.apply {
            discover(listOf(FoundAccount("com.google.android.gm", "sam@example.com"), FoundAccount("ch.protonmail.android", "me@proton.me"), FoundAccount("org.example.gone", "x")))
            add("com.fsck.k9", "home", "personal", accountId = "uuid-1")
            moveApp(listOf("com.google.android.gm", "com.fsck.k9"), "com.fsck.k9", -1)
            toggleFolded("ch.protonmail.android")
        }
        val saved = MailAccounts(old.settings, old.mailIds)
        saved.accounts.value.first { it.pkg == "org.example.gone" }.let { saved.remove(it.id) }
        saved.accounts.value.first { it.pkg == "ch.protonmail.android" }.let { saved.setHidden(it.id, true) }
        val before = saved.accounts.value

        val new = Install("io.github.xerootg.gemstone.debug")
        val restore = new.backup.open(old.backup.export(passphrase, FastKdf).bytes, passphrase) as Restore.Ready
        new.backup.stage(restore.snapshot)
        new.backup.applyStaged()

        val after = MailAccounts(new.settings, new.mailIds)
        // K-9's id names the app as set up on the old phone, so it stays behind: the account is
        // picked again from the app's shortcut list rather than opening another account.
        val withoutIds = before.map { it.copy(accountId = null, accountRef = null) }
        assertEquals(withoutIds, after.accounts.value)
        assertEquals(MailAccount(before[2].id, "com.fsck.k9", "home", "personal", named = true), after.accounts.value[2])
        assertEquals(listOf("com.fsck.k9", "com.google.android.gm"), after.appOrder.value)
        assertEquals(setOf("ch.protonmail.android"), after.folded.value)
        // What was removed stays removed in the new install.
        after.discover(listOf(FoundAccount("org.example.gone", "x")))
        assertEquals(withoutIds, after.accounts.value)
        // The summary counts them, and names no account.
        val lines = BackupSummary.of(restore.snapshot)
        assertTrue("3 mail accounts" in lines)
        assertTrue(lines.none { "example.com" in it || "proton.me" in it })
    }
}
