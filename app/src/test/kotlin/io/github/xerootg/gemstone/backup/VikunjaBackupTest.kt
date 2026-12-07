package io.github.xerootg.gemstone.backup

import io.github.xerootg.gemstone.data.StoredFiles
import io.github.xerootg.gemstone.todo.vikunja.VikunjaAccount
import io.github.xerootg.gemstone.todo.vikunja.VikunjaSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VikunjaBackupTest {
    private val passphrase = "correct horse".toCharArray()
    private val session = VikunjaSession("jwt.payload.sig", "refresh-1")

    private fun move(from: Install, to: Install): Restore.Ready {
        val restore = to.backup.open(from.backup.export(passphrase, FastKdf).bytes, passphrase) as Restore.Ready
        to.backup.stage(restore.snapshot)
        to.backup.applyStaged()
        return restore
    }

    @Test
    fun theSessionGoesAcrossSealedByTheNewInstallsOwnKeyStoreWithTheRestOfTheAccount() {
        val old = Install("io.github.xerootg.gemstone")
        VikunjaAccount(old.signIns, old.box).apply {
            save("https://tasks.example/", "https://tasks.example/", "sam", "authentik", session)
            chooseProject(4)
        }
        val new = Install("io.github.xerootg.gemstone.debug")
        val restore = move(old, new)

        val account = VikunjaAccount(new.signIns, new.box)
        assertEquals(session, account.session())
        assertEquals(VikunjaAccount.State.SignedIn("https://tasks.example/", "https://tasks.example/", "sam", "authentik", 4), account.state.value)
        assertTrue("vikunja: signed in" in BackupSummary.of(restore.snapshot))
        // Stored sealed by the new install's key store: neither token is readable in what is kept.
        val stored = new.signIns.map[VikunjaAccount.KEY] as String
        assertFalse("refresh-1" in stored || "jwt.payload.sig" in stored)
        // The old install's seal does not open it.
        assertNull(VikunjaAccount(new.signIns, old.box).session())
    }

    @Test
    fun theExportHoldsNoTokenInTheOpenAndTheImportWaitingHoldsItSealed() {
        val old = Install("a")
        VikunjaAccount(old.signIns, old.box).save("https://tasks.example/", "https://tasks.example/", "sam", "authentik", session)
        val new = Install("b")
        val restore = new.backup.open(old.backup.export(passphrase, FastKdf).bytes, passphrase) as Restore.Ready
        new.backup.stage(restore.snapshot)
        assertFalse(new.staged.map.values.any { "refresh-1" in it || "jwt.payload.sig" in it })
    }

    @Test
    fun anAccountSignedOutGoesAsItsAddressAloneAndSaysSo() {
        val old = Install("a")
        VikunjaAccount(old.signIns, old.box).apply {
            save("https://tasks.example/", "https://tasks.example/", "sam", "authentik", session)
            expire(session)
        }
        val new = Install("b")
        val restore = move(old, new)
        assertEquals(VikunjaAccount.State.SignedOut("https://tasks.example/", VikunjaAccount.SIGN_IN_AGAIN), VikunjaAccount(new.signIns, new.box).state.value)
        assertTrue("vikunja: not signed in" in BackupSummary.of(restore.snapshot))
    }

    @Test
    fun anExportFromBeforeVikunjaStillImportsAndLeavesNoAccount() {
        val old = Install("a")
        old.settings.map["theme"] = "dark"
        // As an older version wrote it: sign-ins without the account at all.
        val before = old.backup.export(passphrase, FastKdf).bytes
        val new = Install("b")
        VikunjaAccount(new.signIns, new.box).save("https://other.example/", "https://other.example/", "x", "y", session)
        val restore = new.backup.open(before, passphrase) as Restore.Ready
        new.backup.stage(restore.snapshot)
        assertEquals(Applied.Done, new.backup.applyStaged())
        assertEquals(VikunjaAccount.State.SignedOut(), VikunjaAccount(new.signIns, new.box).state.value)
        assertEquals("dark", new.file(StoredFiles.SETTINGS).map["theme"])
    }

    @Test
    fun anAccountCarriedWithItsSessionInTheOpenIsRefused() {
        val plain = """{"server":"https://tasks.example/","frontend":"https://tasks.example/","session":"{\"jwt\":\"x\"}"}"""
        val file = BackupFile.seal(
            """{"settings":{"${StoredFiles.SIGN_INS}":{"${VikunjaAccount.KEY}":{"type":"text","value":${kotlinx.serialization.json.JsonPrimitive(plain)}}}}}""".toByteArray(),
            passphrase,
            FastKdf,
        )
        assertEquals(Restore.WrongOrDamaged, Install("b").backup.open(file, passphrase))
    }
}
