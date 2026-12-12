package io.github.xerootg.gemstone.backup

import io.github.xerootg.gemstone.email.MailAccount
import io.github.xerootg.gemstone.email.MailAccounts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MailBackupTest {
    private val passphrase = "correct horse".toCharArray()

    @Test
    fun theAccountsTheirNamesOrderAndWhatWasRemovedComeAcross() {
        val old = Install("io.github.xerootg.gemstone")
        var next = 0
        MailAccounts(old.settings) { "id${next++}" }.apply {
            discover(listOf("com.google.android.gm" to "sam@example.com", "ch.protonmail.android" to "me@proton.me", "org.example.gone" to "x"))
            add("com.fsck.k9", "home", "personal", accountId = "uuid-1")
        }
        val saved = MailAccounts(old.settings)
        saved.accounts.value.first { it.pkg == "org.example.gone" }.let { saved.remove(it.id) }
        saved.accounts.value.first { it.pkg == "ch.protonmail.android" }.let { saved.setHidden(it.id, true) }
        val before = saved.accounts.value

        val new = Install("io.github.xerootg.gemstone.debug")
        val restore = new.backup.open(old.backup.export(passphrase, FastKdf).bytes, passphrase) as Restore.Ready
        new.backup.stage(restore.snapshot)
        new.backup.applyStaged()

        val after = MailAccounts(new.settings)
        assertEquals(before, after.accounts.value)
        assertEquals(MailAccount(before[2].id, "com.fsck.k9", "home", "personal", "uuid-1"), after.accounts.value[2])
        // What was removed stays removed in the new install.
        after.discover(listOf("org.example.gone" to "x"))
        assertEquals(before, after.accounts.value)
        // The summary counts them, and names no account.
        val lines = BackupSummary.of(restore.snapshot)
        assertTrue("3 mail accounts" in lines)
        assertTrue(lines.none { "example.com" in it || "proton.me" in it })
    }
}
