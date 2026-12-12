package io.github.xerootg.gemstone.chats

import io.github.xerootg.gemstone.backup.BackupSummary
import io.github.xerootg.gemstone.backup.FastKdf
import io.github.xerootg.gemstone.backup.Install
import io.github.xerootg.gemstone.backup.Restore
import io.github.xerootg.gemstone.backup.Stored
import io.github.xerootg.gemstone.data.Pin
import io.github.xerootg.gemstone.data.Prefs
import io.github.xerootg.gemstone.data.StoredFiles
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class ChatLinkStoreTest {
    private val passphrase = "correct horse battery staple".toCharArray()
    private val link = ChatLink("", "ana", "discord", "https://discord.com/channels/@me/424242424242424242")

    /** Home's pins as a list, each change waiting at [gate] first when one is set. */
    private class FakePins : ChatPins {
        val pins = mutableListOf<Pin.ChatLink>()
        val unpinned = mutableListOf<String>()
        var gate: CompletableDeferred<Unit>? = null
        var reached = CompletableDeferred<Unit>()

        override suspend fun pinned(link: ChatLink, adding: Boolean) {
            reached.complete(Unit)
            gate?.await()
            val pin = chatPin(link)
            if (adding) {
                if (pins.none { it.id == link.id }) pins += pin
            } else {
                pins.replaceAll { if (it.id == link.id) pin else it }
            }
        }

        override suspend fun unpinned(id: String) {
            reached.complete(Unit)
            gate?.await()
            unpinned += id
            pins.removeAll { it.id == id }
        }
    }

    // Everything runs on the test's one thread and clock: the application's scope is the test's
    // background one (its own job, never the test's, so cancelling a caller leaves it be), and
    // the work kept off the main thread goes to the same scheduler.
    private fun TestScope.links(install: Install, pins: FakePins = FakePins()) =
        ChatLinks(install.signIns, install.box, backgroundScope, pins, StandardTestDispatcher(testScheduler))

    // A caller's own scope, a page's or a row's, on the test's scheduler too.
    private fun TestScope.caller() = CoroutineScope(coroutineContext + Job())

    private suspend fun ChatLinks.save(link: ChatLink, adding: Boolean) = save(UUID.randomUUID().toString(), link, adding).kept()

    private suspend fun Deferred<ChatLinkSave>.kept() = (await() as? ChatLinkSave.Kept)?.link

    @Test
    fun linksAreKeptOnlySealedAndReadBack() = runTest {
        val install = Install("a")
        val kept = links(install).save(link, adding = true)!!
        assertTrue(kept.id.isNotEmpty())
        val stored = install.signIns.get(ChatLinks.KEY)!!
        // Sealed text is random-looking letters and digits, which can hold "ana" by chance; what
        // the link would look like written out in plain has quotes and an @, which it never has.
        assertFalse("nothing of the link in plain", stored.contains("\"ana\"") || stored.contains("@me/424242"))
        assertTrue("the link is in the sealed text", install.box.open(stored)!!.contains("@me/424242424242424242"))
        val again = links(install).apply { load() }
        assertEquals(listOf(kept), again.store.items.value)
        assertEquals(listOf(kept), again.of(ChatApp.Discord, "com.discord") { true })
        assertEquals(emptyList<ChatLink>(), again.of(ChatApp.Signal, "org.thoughtcrime.securesms") { true })
    }

    @Test
    fun editingKeepsItsPlaceAndRemovingTakesItsPinWithIt() = runTest {
        val install = Install("a")
        val pins = FakePins()
        val store = links(install, pins)
        val first = store.save(link, adding = true)!!
        val second = store.save(link.copy(name = "server"), adding = true)!!
        assertEquals("a new link goes on home as it is saved", listOf(chatPin(first), chatPin(second)), pins.pins)
        store.save(first.copy(name = "ana b"), adding = false)
        assertEquals(listOf("ana b", "server"), store.store.items.value!!.map { it.name })
        assertEquals("an edited one renames its pin", "ana b", pins.pins.first().name)
        assertTrue(store.remove(first.id).await())
        assertEquals(listOf(first.id), pins.unpinned)
        assertEquals(listOf(second), store.store.items.value)
    }

    @Test
    fun aListThatCannotBeOpenedIsNeitherShownNorWrittenOver() = runTest {
        val install = Install("a")
        install.signIns.put(ChatLinks.KEY, "not sealed by this install")
        val store = links(install).apply { load() }
        assertTrue(store.store.unreadable.value)
        assertEquals(emptyList<ChatLink>(), store.of(ChatApp.Discord, "com.discord") { true })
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

    @Test
    fun aSaveFinishesWithItsPinWhenThePageThatAskedIsGone() = runTest {
        val install = Install("a")
        val pins = FakePins().apply { gate = CompletableDeferred() }
        val store = links(install, pins)
        val draft = "draft-1"
        // The page waits on the save in its own scope, which closes partway through.
        val page = caller()
        val waiting = page.async { store.save(draft, link, adding = true).kept() }
        pins.reached.await()
        page.cancel()
        assertTrue(waiting.isCancelled)
        pins.gate!!.complete(Unit)
        val kept = store.saving(draft)!!.kept()!!
        assertEquals(listOf(kept), store.store.items.value)
        assertEquals("kept and pinned together", listOf(chatPin(kept)), pins.pins)
    }

    @Test
    fun savingOneDraftAgainChangesItsLinkInsteadOfAddingAnother() = runTest {
        val install = Install("a")
        val pins = FakePins()
        val store = links(install, pins)
        val first = store.save("draft-1", link, adding = true).kept()!!
        val again = store.save("draft-1", link.copy(name = "ana b"), adding = true).kept()!!
        assertEquals(first.id, again.id)
        assertEquals(listOf("ana b"), store.store.items.value!!.map { it.name })
        assertEquals(listOf(chatPin(again)), pins.pins)
        // Two saves of one draft at once still keep one link.
        val (a, b) = listOf(store.save("draft-2", link, adding = true), store.save("draft-2", link, adding = true)).map { it.kept()!! }
        assertEquals(a.id, b.id)
        assertEquals(2, store.store.items.value!!.size)
        // Another form adds its own.
        store.save("draft-3", link, adding = true).kept()
        assertEquals(3, store.store.items.value!!.size)
    }

    @Test
    fun aDraftSavedAgainAfterItsLinkWasRemovedIsKeptAnew() = runTest {
        val install = Install("a")
        val pins = FakePins()
        val store = links(install, pins)
        val first = store.save("draft-1", link, adding = true).kept()!!
        store.remove(first.id).await()
        val again = store.save("draft-1", link, adding = true).kept()!!
        assertEquals(listOf(again), store.store.items.value)
        assertEquals(listOf(chatPin(again)), pins.pins)
    }

    @Test
    fun removingFinishesWithItsUnpinWhenTheRowThatAskedIsGone() = runTest {
        val install = Install("a")
        val pins = FakePins()
        val store = links(install, pins)
        val kept = store.save(link, adding = true)!!
        // Fresh signals: the save above already reached its pin.
        pins.gate = CompletableDeferred()
        pins.reached = CompletableDeferred()
        val row = caller()
        val asked = row.async { store.remove(kept.id).await() }
        pins.reached.await()
        row.cancel()
        pins.gate!!.complete(Unit)
        // A later change waits behind the removal, so once it is done the removal is too.
        store.save(link.copy(name = "next"), adding = true)
        assertTrue(asked.isCancelled)
        assertEquals(listOf("next"), store.store.items.value!!.map { it.name })
        assertEquals(listOf(kept.id), pins.unpinned)
        assertFalse("no pin left for the removed link", pins.pins.any { it.id == kept.id })
    }

    @Test
    fun eachPackageOfAnAppListsTheLinksAddedFromIt() {
        val personal = "com.whatsapp"
        val business = "com.whatsapp.w4b"
        val base = ChatLink("", "x", "whatsapp", "https://wa.me/15551234567")
        val fromPersonal = base.copy(id = "p", pkg = personal)
        val fromBusiness = base.copy(id = "b", pkg = business)
        val older = base.copy(id = "o", pkg = null)
        val other = ChatLink("d", "ana", "discord", "https://discord.com/channels/@me/1", pkg = null)
        val all = listOf(fromPersonal, fromBusiness, older, other)
        val both = { _: String -> true }
        assertEquals(listOf(fromPersonal, older), linksFor(all, ChatApp.WhatsApp, personal, both))
        assertEquals(listOf(fromBusiness), linksFor(all, ChatApp.WhatsApp, business, both))
        // With only the business app installed, links kept with no package show there.
        val onlyBusiness = { pkg: String -> pkg == business }
        assertEquals(listOf(fromBusiness, older), linksFor(all, ChatApp.WhatsApp, business, onlyBusiness))
        assertEquals(listOf(other), linksFor(all, ChatApp.Discord, "com.discord", both))
    }

    @Test
    fun anEditOfALinkRemovedMeanwhileSaysSoAndBringsNothingBack() = runTest {
        val install = Install("a")
        val pins = FakePins()
        val store = links(install, pins)
        val kept = store.save(link, adding = true)!!
        store.remove(kept.id).await()
        assertEquals(ChatLinkSave.Gone, store.save("edit-1", kept.copy(name = "ana b"), adding = false).await())
        assertEquals(emptyList<ChatLink>(), store.store.items.value)
        assertEquals(emptyList<Pin.ChatLink>(), pins.pins)
    }
}
