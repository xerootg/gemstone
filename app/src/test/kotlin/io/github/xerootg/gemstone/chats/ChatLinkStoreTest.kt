package io.github.xerootg.gemstone.chats

import io.github.xerootg.gemstone.backup.BackupSummary
import io.github.xerootg.gemstone.backup.FastKdf
import io.github.xerootg.gemstone.backup.Install
import io.github.xerootg.gemstone.backup.Restore
import io.github.xerootg.gemstone.backup.Stored
import io.github.xerootg.gemstone.data.Pin
import io.github.xerootg.gemstone.data.Prefs
import io.github.xerootg.gemstone.data.StoredFiles
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatLinkStoreTest {
    private val passphrase = "correct horse battery staple".toCharArray()
    private val link = ChatLink("", "ana", "discord", "https://discord.com/channels/@me/424242424242424242")

    private fun links(install: Install, unpinned: MutableList<String> = mutableListOf()) =
        ChatLinks(install.signIns, install.box) { unpinned += it }

    @Test
    fun linksAreKeptOnlySealedAndReadBack() = runTest {
        val install = Install("a")
        val kept = links(install).save(link, adding = true)!!
        assertTrue(kept.id.isNotEmpty())
        val stored = install.signIns.get(ChatLinks.KEY)!!
        assertFalse("nothing of the link in plain", stored.contains("424242") || stored.contains("ana"))
        val again = links(install).apply { load() }
        assertEquals(listOf(kept), again.store.items.value)
        assertEquals(listOf(kept), again.of(ChatApp.Discord))
        assertEquals(emptyList<ChatLink>(), again.of(ChatApp.Signal))
    }

    @Test
    fun editingKeepsItsPlaceAndRemovingTakesItsPinWithIt() = runTest {
        val install = Install("a")
        val unpinned = mutableListOf<String>()
        val store = links(install, unpinned)
        val first = store.save(link, adding = true)!!
        val second = store.save(link.copy(name = "server"), adding = true)!!
        store.save(first.copy(name = "ana b"), adding = false)
        assertEquals(listOf("ana b", "server"), store.store.items.value!!.map { it.name })
        assertTrue(store.remove(first.id))
        assertEquals(listOf(first.id), unpinned)
        assertEquals(listOf(second), store.store.items.value)
    }

    @Test
    fun aListThatCannotBeOpenedIsNeitherShownNorWrittenOver() = runTest {
        val install = Install("a")
        install.signIns.put(ChatLinks.KEY, "not sealed by this install")
        val store = links(install).apply { load() }
        assertTrue(store.store.unreadable.value)
        assertEquals(emptyList<ChatLink>(), store.of(ChatApp.Discord))
        assertNull(store.save(link, adding = true))
        assertEquals("not sealed by this install", install.signIns.get(ChatLinks.KEY))
    }

    @Test
    fun linksAndTheirPinsTravelInTheExportSealedAgainByTheNewInstall() = runTest {
        val old = Install("a")
        val kept = links(old).save(link, adding = true)!!
        old.settings.map[Prefs.KEY_PINS] = chatPin(kept).encoded
        val (snapshot, unopened) = old.backup.snapshot()
        assertEquals(0, unopened)
        assertTrue("carried opened, inside the sealed file only", snapshot.settings.getValue(StoredFiles.SIGN_INS)[ChatLinks.KEY] is Stored.Secret)
        assertTrue("1 conversation link" in BackupSummary.of(snapshot))
        assertFalse(BackupSummary.of(snapshot).joinToString("\n").contains("424242"))

        val file = old.backup.export(passphrase, FastKdf).bytes
        assertFalse(String(file, Charsets.ISO_8859_1).contains("424242"))
        val new = Install("b")
        new.backup.stage((new.backup.open(file, passphrase) as Restore.Ready).snapshot)
        new.backup.applyStaged()

        val sealed = new.signIns.get(ChatLinks.KEY)
        assertNotNull(sealed)
        assertNull("the old install's key opens nothing here", old.box.open(sealed!!))
        assertEquals(listOf(kept), links(new).apply { load() }.store.items.value)
        assertEquals(chatPin(kept), Pin.decode(new.settings.map[Prefs.KEY_PINS] as String))
    }
}
