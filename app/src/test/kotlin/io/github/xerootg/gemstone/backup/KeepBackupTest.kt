package io.github.xerootg.gemstone.backup

import android.app.Application
import android.content.Context
import io.github.xerootg.gemstone.data.StoredFiles
import io.github.xerootg.gemstone.keep.KeepAccount
import io.github.xerootg.gemstone.keep.KeepLists
import io.github.xerootg.gemstone.sources.feeds.FileBlobs
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class KeepBackupTest {
    private val passphrase = "correct horse battery staple".toCharArray()
    private val signIn = """{"email":"owner@example.com","token":"aas_et/master-1","deviceId":"0123456789abcdef"}"""

    private fun signedIn(packageName: String) = Install(packageName).apply {
        signIns.put(KeepAccount.KEY, box.seal(signIn))
        signIns.put(KeepAccount.ACCESS, box.seal("""{"email":"owner@example.com","token":"ya29.access-1","expires":1}"""))
    }

    private fun move(from: Install, to: Install) {
        val file = from.backup.export(passphrase, FastKdf).bytes
        assertFalse("nothing readable in the file", String(file, Charsets.ISO_8859_1).contains("aas_et"))
        val restore = to.backup.open(file, passphrase) as Restore.Ready
        to.backup.stage(restore.snapshot)
        to.backup.applyStaged()
    }

    @Test
    fun `the master token comes across sealed again by the new install, and the access token stays behind`() {
        val old = signedIn("a")
        val new = Install("b")
        move(old, new)
        assertEquals(signIn, new.box.open(new.signIns.get(KeepAccount.KEY)!!))
        assertNull("the old install's key opens nothing here", old.box.open(new.signIns.get(KeepAccount.KEY)!!))
        assertNull(new.signIns.get(KeepAccount.ACCESS))
    }

    @Test
    fun `the export carries the master token as a secret, and the summary says only whether it is there`() {
        val (snapshot, unopened) = signedIn("a").backup.snapshot()
        assertEquals(0, unopened)
        val signIns = snapshot.settings.getValue(StoredFiles.SIGN_INS)
        assertEquals(Stored.Secret(signIn), signIns[KeepAccount.KEY])
        assertFalse(KeepAccount.ACCESS in signIns)
        val lines = BackupSummary.of(snapshot)
        assertTrue("google keep: signed in" in lines)
        assertFalse(lines.joinToString("\n").contains("owner@example.com"))
        assertTrue("google keep: not signed in" in BackupSummary.of(Install("c").backup.snapshot().first))
    }

    @Test
    fun `an export from before google keep imports, and takes the place of a keep sign-in held here`() {
        val file = javaClass.getResourceAsStream("/backup/before-rename.bin")!!.use { it.readBytes() }
        val new = signedIn("io.github.xerootg.gemstone")
        val restore = new.backup.open(file, "fixture passphrase".toCharArray()) as Restore.Ready
        new.backup.stage(restore.snapshot)
        assertEquals(Applied.Done, new.backup.applyStaged())
        assertNull("replaced, not merged", new.signIns.get(KeepAccount.KEY))
    }

    @Test
    fun `the notes last read stay out of the export`() {
        val context = RuntimeEnvironment.getApplication()
        FileBlobs(File(context.noBackupFilesDir, StoredFiles.KEEP_NOTES_DIR))
            .write(KeepLists.FILE, """{"account":"owner@example.com","nodes":[{"id":"n","text":"a private shopping list"}]}""")
        val box = InstallBox()
        context.getSharedPreferences(StoredFiles.SIGN_INS, Context.MODE_PRIVATE).edit().putString(KeepAccount.KEY, box.seal(signIn)).commit()
        val (snapshot, _) = settingsBackup(context, box).snapshot()
        val carried = Json.encodeToString(Snapshot.serializer(), snapshot)
        assertFalse(carried.contains("a private shopping list"))
        assertTrue(carried.contains("aas_et/master-1"))
        assertFalse(StoredFiles.KEEP_NOTES_DIR in FileAreas.all)
    }
}
