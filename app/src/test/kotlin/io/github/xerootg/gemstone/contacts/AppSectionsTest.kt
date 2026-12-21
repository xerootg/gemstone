package io.github.xerootg.gemstone.contacts

import android.Manifest
import android.app.Application
import android.provider.ContactsContract
import io.github.xerootg.gemstone.chats.ChatLink
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

private const val DiscordPkg = "com.discord"

/**
 * The apps that get a page among the contacts: who each reaches by the rows its accounts gave
 * the address book, and the conversation links saved in it (Discord adds nothing to the address
 * book, so its page holds links alone).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AppSectionsTest {
    private val context = RuntimeEnvironment.getApplication()

    @Before
    fun provider() {
        Robolectric.setupContentProvider(FakeContacts::class.java, ContactsContract.AUTHORITY)
        FakeContacts.rows += listOf(
            FakeRow(70, 7, 700, "com.google", Phone, null, "+1 555 0100"),
            FakeRow(71, 7, 701, SignalPkg, SignalChat, "Signal", "Message +1 555 0100"),
            FakeRow(72, 7, 701, SignalPkg, SignalCall, "Signal", "Signal call +1 555 0100"),
            FakeRow(73, 7, 702, WhatsAppPkg, WhatsAppChat, "WhatsApp", "Message +1 555 0100"),
            FakeRow(80, 8, 800, SignalPkg, SignalChat, "Signal", "Message +1 555 0101"),
            // Only a call, which Signal opens only for callers that may place calls: not listed.
            FakeRow(90, 9, 900, SignalPkg, SignalCall, "Signal", "Signal call +1 555 0102"),
        )
    }

    @After
    fun clear() {
        FakeContacts.rows.clear()
        FakeContacts.failing = false
        FakeContacts.answeringNull.clear()
    }

    @Test
    fun withoutAccessNobodyIsReached() = runBlocking {
        assertEquals(emptyMap<String, Set<Long>>(), ContactApps(context, FakeLook()).reach())
    }

    @Test
    fun eachAppReachesThePeopleItsAccountsAddedAnOpenableRowFor() = runBlocking {
        shadowOf(context).grantPermissions(Manifest.permission.READ_CONTACTS)
        val reach = ContactApps(context, FakeLook()).reach()
        assertEquals(setOf(SignalPkg, WhatsAppPkg), reach.keys)
        assertEquals(setOf(7L, 8L), reach.getValue(SignalPkg))
        assertEquals(setOf(7L), reach.getValue(WhatsAppPkg))
    }

    @Test
    fun anAppTurnedOffReachesNobody() = runBlocking {
        shadowOf(context).grantPermissions(Manifest.permission.READ_CONTACTS)
        val reach = ContactApps(context, FakeLook(off = setOf(WhatsAppPkg))).reach()
        assertEquals(setOf(SignalPkg), reach.keys)
    }

    @Test
    fun anUnreadableProviderReachesNobodyInsteadOfFailing() = runBlocking {
        shadowOf(context).grantPermissions(Manifest.permission.READ_CONTACTS)
        FakeContacts.failing = true
        assertEquals(emptyMap<String, Set<Long>>(), ContactApps(context, FakeLook()).reach())
    }

    private val names = mapOf(SignalPkg to "Signal", WhatsAppPkg to "WhatsApp", DiscordPkg to "Discord")
    private fun sections(reach: Map<String, Set<Long>>, links: List<ChatLink>, installed: Set<String>, known: Set<Long>? = null) =
        appSections(reach, links, names::get, { it in installed }, known)

    private val discordLink = ChatLink("d1", "ana", "discord", "https://discord.com/channels/@me/123")

    @Test
    fun discordHasAPageOfItsLinksAlone() {
        val found = sections(mapOf(SignalPkg to setOf(7L)), listOf(discordLink), setOf(SignalPkg, DiscordPkg))
        assertEquals(listOf("Discord", "Signal"), found.map { it.label })
        assertEquals(listOf(discordLink), found[0].links)
        assertEquals(emptySet<Long>(), found[0].contactIds)
        assertEquals(setOf(7L), found[1].contactIds)
    }

    @Test
    fun anAppNotOnThePhoneHasNoPage() {
        val found = sections(mapOf(SignalPkg to setOf(7L)), listOf(discordLink), setOf(SignalPkg))
        assertEquals(listOf("Signal"), found.map { it.label })
    }

    @Test
    fun anAppWithNothingToShowHasNoPage() {
        assertEquals(emptyList<AppSection>(), sections(emptyMap(), emptyList(), setOf(SignalPkg, DiscordPkg)))
    }

    @Test
    fun peopleTheListDoesNotHoldLeaveNoPage() {
        val reach = mapOf(SignalPkg to setOf(7L), WhatsAppPkg to setOf(99L))
        val found = sections(reach, emptyList(), setOf(SignalPkg, WhatsAppPkg), known = setOf(7L, 8L))
        assertEquals(listOf("Signal"), found.map { it.label })
        assertEquals(setOf(7L), found[0].contactIds)
    }

    @Test
    fun aLinkShowsOnThePageOfThePackageItWasAddedFrom() {
        val business = "com.whatsapp.w4b"
        val link = ChatLink("w1", "shop", "whatsapp", "https://wa.me/15550100", business)
        val found = sections(emptyMap(), listOf(link), setOf(WhatsAppPkg, business))
        assertEquals(listOf(business), found.map { it.pkg })
        assertEquals(listOf(link), found[0].links)
    }
}
