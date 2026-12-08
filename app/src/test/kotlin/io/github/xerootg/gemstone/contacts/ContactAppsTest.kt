package io.github.xerootg.gemstone.contacts

import android.Manifest
import android.app.Application
import android.provider.ContactsContract
import io.github.xerootg.gemstone.data.Pin
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Reading a contact's rows from the provider, finding a pinned one again (on a phone where the
 * rows are numbered differently, as after an import), and opening one, which only hands an
 * intent to the system: no app is started here.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ContactAppsTest {
    private val context = RuntimeEnvironment.getApplication()

    @Before
    fun provider() {
        Robolectric.setupContentProvider(FakeContacts::class.java, ContactsContract.AUTHORITY)
        FakeContacts.lookups["ana-key"] = 7
        FakeContacts.rows += listOf(
            FakeRow(70, 7, 700, "com.google", Phone, null, "+1 555 0100"),
            FakeRow(71, 7, 701, SignalPkg, SignalChat, "Signal", "Message +1 555 0100"),
            FakeRow(72, 7, 701, SignalPkg, SignalCall, "Signal", "Signal call +1 555 0100"),
            FakeRow(73, 7, 702, WhatsAppPkg, WhatsAppChat, "WhatsApp", "Message +1 555 0100"),
        )
    }

    @After
    fun clear() {
        FakeContacts.lookups.clear()
        FakeContacts.rows.clear()
        FakeContacts.failing = false
        FakeContacts.answeringNull.clear()
    }

    @Test
    fun withoutAccessNothingIsRead() = runBlocking {
        val apps = ContactApps(context, FakeLook())
        assertEquals(emptyList<AppMethod>(), apps.of(7))
        val pin = Pin.Method("ana-key", "Ana", SignalChat, SignalPkg, "Message +1 555 0100", "Signal")
        assertEquals(MethodState.NoAccess, apps.find(pin))
    }

    @Test
    fun aContactsRowsAreReadWithTheirAppsAccounts() = runBlocking {
        shadowOf(context).grantPermissions(Manifest.permission.READ_CONTACTS)
        val methods = ContactApps(context, FakeLook()).of(7)
        assertEquals(listOf(71L, 72L, 73L), methods.map { it.dataId })
        assertEquals(listOf(SignalPkg, SignalPkg, WhatsAppPkg), methods.map { it.pkg })
    }

    @Test
    fun anImportedPinFindsItsRowUnderTheNumbersOfThisPhone() = runBlocking {
        shadowOf(context).grantPermissions(Manifest.permission.READ_CONTACTS)
        // As written into the export on another phone, where the rows had other numbers.
        val exported = Pin.Method("ana-key", "Ana", WhatsAppChat, WhatsAppPkg, "Message +1 555 0100", "WhatsApp").encoded
        val pin = Pin.decode(exported) as Pin.Method
        val found = ContactApps(context, FakeLook()).find(pin)
        assertEquals(73L, (found as MethodState.Ready).method.dataId)
    }

    @Test
    fun aPinGoesGreyWhenItsContactAppOrRowIsGone() = runBlocking {
        shadowOf(context).grantPermissions(Manifest.permission.READ_CONTACTS)
        val apps = ContactApps(context, FakeLook())
        val chat = Pin.Method("ana-key", "Ana", SignalChat, SignalPkg, "Message +1 555 0100", "Signal")
        assertEquals(MethodState.ContactGone, apps.find(chat.copy(lookup = "someone-else")))
        assertEquals(MethodState.AppGone, ContactApps(context, FakeLook(installed = setOf(WhatsAppPkg))).find(chat))
        assertEquals(MethodState.AppOff, ContactApps(context, FakeLook(off = setOf(SignalPkg))).find(chat))
        FakeContacts.rows.removeAll { it.id == 71L }
        assertEquals(MethodState.MethodGone, apps.find(chat))
    }

    @Test
    fun contactsThatCannotBeReadAreNotTakenAsGone() = runBlocking {
        shadowOf(context).grantPermissions(Manifest.permission.READ_CONTACTS)
        val apps = ContactApps(context, FakeLook())
        FakeContacts.failing = true
        val chat = Pin.Method("ana-key", "Ana", SignalChat, SignalPkg, "Message +1 555 0100", "Signal")
        assertEquals(MethodState.Unreadable, apps.find(chat))
        assertEquals(emptyList<AppMethod>(), apps.of(7))
    }

    @Test
    fun noAnswerFromTheProviderIsNotTakenAsGone() = runBlocking {
        shadowOf(context).grantPermissions(Manifest.permission.READ_CONTACTS)
        val apps = ContactApps(context, FakeLook())
        val chat = Pin.Method("ana-key", "Ana", SignalChat, SignalPkg, "Message +1 555 0100", "Signal")
        // Each question in turn: the contact, whose accounts its rows are, and the rows.
        for (table in listOf("contacts", "raw_contacts", "data")) {
            FakeContacts.answeringNull.clear()
            FakeContacts.answeringNull += table
            assertEquals(table, MethodState.Unreadable, apps.find(chat))
        }
        assertEquals(emptyList<AppMethod>(), apps.of(7))
    }

    @Test
    fun aContactsAppIsAskedAboutOnceARead() = runBlocking {
        shadowOf(context).grantPermissions(Manifest.permission.READ_CONTACTS)
        val look = FakeLook()
        ContactApps(context, look).of(7)
        assertEquals(mapOf(SignalPkg to 1, WhatsAppPkg to 1), look.kindsRead)
    }

    @Test
    fun aRowPinnedUnderAnOlderLookupKeyOrWordsShowsAsPinned() = runBlocking {
        shadowOf(context).grantPermissions(Manifest.permission.READ_CONTACTS)
        // The same contact under the key it had before a join, and the row's words as they were then.
        FakeContacts.lookups["ana-old-key"] = 7
        val apps = ContactApps(context, FakeLook())
        val methods = apps.of(7)
        val chat = methods.first { it.mime == SignalChat }
        val earlier = Pin.Method("ana-old-key", "Ana", SignalChat, SignalPkg, "Message +15550100", "Signal")
        val someoneElse = earlier.copy(lookup = "bo-key")
        assertEquals(earlier, apps.pinFor(chat, methods, 7, listOf(someoneElse, earlier)))
        assertNull(apps.pinFor(chat, methods, 7, listOf(someoneElse)))
    }

    @Test
    fun openingHandsTheRowToItsAppOnly() {
        val method = AppMethod(71, SignalChat, SignalPkg, "Signal", "Message +1 555 0100", null)
        assertEquals(true, ContactApps(context, FakeLook()).open(method))
        val started = shadowOf(context).nextStartedActivity
        assertEquals("content://com.android.contacts/data/71", started.data.toString())
        assertEquals(SignalChat, started.type)
        assertEquals(SignalPkg, started.`package`)
        assertNull(shadowOf(context).nextStartedActivity)
    }
}
