package io.github.xerootg.gemstone.backup

import io.github.xerootg.gemstone.data.StoredFiles
import io.github.xerootg.gemstone.nextcloud.NextcloudAccount
import io.github.xerootg.gemstone.nextcloud.NextcloudCleanup
import io.github.xerootg.gemstone.nextcloud.NextcloudLogin
import io.github.xerootg.gemstone.nextcloud.NextcloudLoginFlow
import io.github.xerootg.gemstone.nextcloud.NextcloudWaiting
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NextcloudBackupTest {
    private val passphrase = "correct horse".toCharArray()
    private val login = NextcloudLogin("https://cloud.example/".toHttpUrl(), "sam", "app-pass-123")

    @Test
    fun theAppPasswordGoesAcrossSealedByTheNewInstallsOwnKeyStore() {
        val old = Install("io.github.xerootg.gemstone")
        NextcloudAccount(old.signIns, old.box).save(login)
        val new = Install("io.github.xerootg.gemstone.debug")
        val restore = new.backup.open(old.backup.export(passphrase, FastKdf).bytes, passphrase) as Restore.Ready
        // Carried opened in the export's sealed payload, and sealed again while it waits for the restart.
        assertTrue(restore.snapshot.settings[StoredFiles.SIGN_INS]!![NextcloudAccount.KEY] is Stored.SecretIn)
        new.backup.stage(restore.snapshot)
        assertFalse(new.staged.map.values.any { "app-pass-123" in it })
        assertEquals(Applied.Done, new.backup.applyStaged())

        val account = NextcloudAccount(new.signIns, new.box)
        assertEquals(login, account.login())
        assertEquals(NextcloudAccount.State.SignedIn("https://cloud.example/", "sam", "", ""), account.state.value)
        assertTrue("nextcloud: signed in" in BackupSummary.of(restore.snapshot))
        assertFalse("app-pass-123" in (new.signIns.map[NextcloudAccount.KEY] as String))
        // The old install's seal does not open it.
        assertNull(NextcloudAccount(new.signIns, old.box).login())
    }

    @Test
    fun anAccountSignedOutGoesAsItsAddressAlone() {
        val old = Install("a")
        NextcloudAccount(old.signIns, old.box).apply {
            save(login)
            expire(login)
        }
        val new = Install("b")
        val restore = new.backup.open(old.backup.export(passphrase, FastKdf).bytes, passphrase) as Restore.Ready
        new.backup.stage(restore.snapshot)
        new.backup.applyStaged()
        assertEquals(NextcloudAccount.State.SignedOut("https://cloud.example/", NextcloudAccount.SIGN_IN_AGAIN), NextcloudAccount(new.signIns, new.box).state.value)
        assertTrue("nextcloud: not signed in" in BackupSummary.of(restore.snapshot))
    }

    @Test
    fun anExportFromBeforeNextcloudStillImports() {
        val old = Install("a")
        old.settings.map["theme"] = "dark"
        val before = old.backup.export(passphrase, FastKdf).bytes
        val new = Install("b")
        NextcloudAccount(new.signIns, new.box).save(login)
        val restore = new.backup.open(before, passphrase) as Restore.Ready
        assertFalse(BackupSummary.of(restore.snapshot).any { it.startsWith("nextcloud") })
        new.backup.stage(restore.snapshot)
        assertEquals(Applied.Done, new.backup.applyStaged())
        assertEquals(NextcloudAccount.State.SignedOut(), NextcloudAccount(new.signIns, new.box).state.value)
        assertEquals("dark", new.file(StoredFiles.SETTINGS).map["theme"])
    }

    @Test
    fun anAccountCarriedWithItsAppPasswordInTheOpenIsRefused() {
        val plain = """{"server":"https://cloud.example/","loginName":"sam","appPassword":"app-pass-123"}"""
        val file = BackupFile.seal(
            """{"settings":{"${StoredFiles.SIGN_INS}":{"${NextcloudAccount.KEY}":{"type":"text","value":${kotlinx.serialization.json.JsonPrimitive(plain)}}}}}""".toByteArray(),
            passphrase,
            FastKdf,
        )
        assertEquals(Restore.WrongOrDamaged, Install("b").backup.open(file, passphrase))
    }

    @Test
    fun aSignInWaitingIsNeitherExportedNorReplacedOnImport() {
        val started = NextcloudLoginFlow.Started("https://cloud.example/".toHttpUrl(), "https://cloud.example/login/v2/flow/x", "poll-token")
        val old = Install("a")
        NextcloudWaiting(old.signIns, old.box).save(started, 1_000L)
        val restore = Install("b").backup.open(old.backup.export(passphrase, FastKdf).bytes, passphrase) as Restore.Ready
        assertNull(restore.snapshot.settings[StoredFiles.SIGN_INS]!![NextcloudWaiting.KEY])

        // One waiting on the install being restored onto stays, for the launcher to pick up.
        val new = Install("c")
        NextcloudWaiting(new.signIns, new.box).save(started, 1_000L)
        new.backup.stage(restore.snapshot)
        assertEquals(Applied.Done, new.backup.applyStaged())
        assertTrue(NextcloudWaiting(new.signIns, new.box).read().single() is NextcloudWaiting.Found.Resumable)
    }

    @Test
    fun theAppPasswordsStillToDeleteAreNeitherExportedNorReplacedOnImport() {
        val old = Install("a")
        val entry = { box: io.github.xerootg.gemstone.sources.SecretBox -> NextcloudCleanup.Entry("1", "https://cloud.example/", "sam", box.seal("old-pass"), failed = true) }
        NextcloudCleanup(old.signIns, old.box).write(listOf(entry(old.box)))
        val restore = Install("b").backup.open(old.backup.export(passphrase, FastKdf).bytes, passphrase) as Restore.Ready
        assertNull(restore.snapshot.settings[StoredFiles.SIGN_INS]!![NextcloudCleanup.KEY])

        // Those this install owes stay: the import does not let them go unasked.
        val new = Install("c")
        NextcloudCleanup(new.signIns, new.box).write(listOf(entry(new.box)))
        new.backup.stage(restore.snapshot)
        assertEquals(Applied.Done, new.backup.applyStaged())
        assertEquals(listOf("1"), NextcloudCleanup(new.signIns, new.box).read().map { it.id })
    }
}
