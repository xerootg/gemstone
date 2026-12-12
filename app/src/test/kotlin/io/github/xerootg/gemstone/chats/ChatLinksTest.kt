package io.github.xerootg.gemstone.chats

import io.github.xerootg.gemstone.Screen
import io.github.xerootg.gemstone.contacts.AppPresence
import io.github.xerootg.gemstone.data.Pin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatLinksTest {
    private fun target(text: String) = readChatLink(text).target
    private fun problem(text: String) = readChatLink(text).problem

    @Test
    fun discordDirectMessagesAndServerChannelsReadInEveryForm() {
        val dm = ChatTarget(ChatApp.Discord, "direct message", "https://discord.com/channels/@me/123456789012345678")
        for (form in listOf(
            "https://discord.com/channels/@me/123456789012345678",
            "  https://discord.com/channels/@me/123456789012345678/ ",
            "discord.com/channels/@me/123456789012345678",
            "http://discord.com/channels/@me/123456789012345678",
            "https://canary.discord.com/channels/@me/123456789012345678",
            "https://ptb.discord.com/channels/@me/123456789012345678",
            "https://discordapp.com/channels/@me/123456789012345678",
            "discord://-/channels/@me/123456789012345678",
            "discord:///channels/@me/123456789012345678",
        )) {
            assertEquals(form, dm, target(form))
        }
        val channel = target("https://ptb.discord.com/channels/111111111111111111/222222222222222222")
        assertEquals(ChatTarget(ChatApp.Discord, "server channel", "https://discord.com/channels/111111111111111111/222222222222222222"), channel)
        // A message's own link opens its channel at that message.
        assertEquals("https://discord.com/channels/1/2/3", target("https://discord.com/channels/1/2/3")?.address)
    }

    @Test
    fun aDiscordLinkThatNamesNoChannelSaysWhatOneLooksLike() {
        for (bad in listOf(
            "https://discord.com/channels/@me",
            "https://discord.com/channels/@me/abc",
            "https://discord.com/invite/abcdef",
            "https://discord.com/channels/@me/1?x=1",
            "https://discord.com/channels/@you/1",
            "https://discord.com/channels/1/2/3/4",
            "discord://-/users/1",
        )) {
            assertNull(bad, target(bad))
            assertEquals(bad, ChatLinkForm.DISCORD, problem(bad))
        }
    }

    @Test
    fun signalLinksReadByNumberOrUsername() {
        assertEquals(ChatTarget(ChatApp.Signal, "chat by number", "https://signal.me/#p/+15555550100"), target("https://signal.me/#p/+15555550100"))
        assertEquals(ChatTarget(ChatApp.Signal, "chat by username", "https://signal.me/#eu/AbC-d_123456789"), target("signal.me/#eu/AbC-d_123456789"))
        for (bad in listOf("https://signal.me/", "https://signal.me/#p/15555550100", "https://signal.me/#p/+1", "https://signal.me/#eu/a!b", "https://signal.me/x#p/+15555550100")) {
            assertEquals(bad, ChatLinkForm.SIGNAL, problem(bad))
        }
    }

    @Test
    fun telegramLinksReadByUsernameInBothForms() {
        val ana = ChatTarget(ChatApp.Telegram, "chat by username", "https://t.me/ana_b")
        assertEquals(ana, target("https://t.me/ana_b"))
        assertEquals(ana, target("t.me/ana_b/"))
        assertEquals(ana, target("tg://resolve?domain=ana_b"))
        for (bad in listOf("https://t.me/ab", "https://t.me/+invitecode", "https://t.me/ana_b?start=x", "tg://resolve?domain=ana_b&start=x", "tg://msg?to=1")) {
            assertEquals(bad, ChatLinkForm.TELEGRAM, problem(bad))
        }
    }

    @Test
    fun whatsAppLinksReadByNumberAndNeverFillInAMessage() {
        assertEquals(ChatTarget(ChatApp.WhatsApp, "chat by number", "https://wa.me/15555550100"), target("https://wa.me/15555550100"))
        for (bad in listOf("https://wa.me/+15555550100", "https://wa.me/15555550100?text=hello", "https://wa.me/", "https://wa.me/abc")) {
            assertEquals(bad, ChatLinkForm.WHATSAPP, problem(bad))
        }
    }

    @Test
    fun anythingElseIsNotAConversationLink() {
        assertEquals(ChatLinkForm.NO_LINK, problem("  "))
        for (bad in listOf("https://example.com/channels/@me/1", "hello there", "mailto:ana@example.com", "ftp://t.me/ana_b", "::")) {
            assertEquals(bad, ChatLinkForm.NOT_A_LINK, problem(bad))
        }
    }

    @Test
    fun theFormNeedsANameAsWellAsALink() {
        assertEquals(ChatLinkForm.NO_NAME, chatLinkProblem(" ", "https://t.me/ana_b"))
        assertEquals(ChatLinkForm.NO_LINK, chatLinkProblem("ana", ""))
        assertNull(chatLinkProblem("ana", "https://t.me/ana_b"))
    }

    @Test
    fun eachAppIsHandedItsWebLinkFirstThenItsOwnScheme() {
        assertEquals(
            listOf("https://discord.com/channels/@me/1", "discord://-/channels/@me/1"),
            appAddresses(target("https://canary.discord.com/channels/@me/1")!!),
        )
        assertEquals(listOf("https://t.me/ana_b", "tg://resolve?domain=ana_b"), appAddresses(target("tg://resolve?domain=ana_b")!!))
        assertEquals(listOf("https://wa.me/15555550100"), appAddresses(target("wa.me/15555550100")!!))
        assertEquals(listOf("https://signal.me/#p/+15555550100"), appAddresses(target("https://signal.me/#p/+15555550100")!!))
    }

    @Test
    fun aSharedTextStartsTheFormWithItsFirstConversationLink() {
        val shared = sharedLinkForm("look at this: <https://discord.com/channels/1/2>, and https://t.me/ana_b.")
        assertEquals(Screen.ChatLinkForm(null, shared = "https://discord.com/channels/1/2", sharedText = false), shared)
        // With none in it, the form starts empty and says so.
        assertEquals(Screen.ChatLinkForm(null, shared = "", sharedText = true), sharedLinkForm("just words https://example.com"))
        assertEquals(Screen.ChatLinkForm(null, shared = "", sharedText = true), sharedLinkForm(null))
    }

    @Test
    fun aLinkTheLengthCapCutsIntoIsNotTaken() {
        // The cap falls inside the number: what is left would be someone else's.
        val long = "x ".repeat(2040) + "https://wa.me/15551234567"
        assertTrue(long.length > 4096)
        assertEquals(Screen.ChatLinkForm(null, shared = "", sharedText = true), sharedLinkForm(long))
        // A whole link before the cap is still found.
        val early = "https://t.me/ana_b " + "x".repeat(5000)
        assertEquals("https://t.me/ana_b", sharedLinkForm(early).shared)
        // A cut that falls on a space keeps the word before it.
        val onSpace = "y".repeat(4077) + " https://t.me/ana_b " + "z"
        assertEquals(4096, onSpace.indexOf(" z"))
        assertEquals("https://t.me/ana_b", sharedLinkForm(onSpace).shared)
    }

    @Test
    fun aLinkIsFoundInSharedTextWhateverIsJoinedOnAroundIt() {
        val cases = mapOf(
            "chat:https://t.me/ana_b" to "https://t.me/ana_b",
            "join us at https://t.me/ana_b!" to "https://t.me/ana_b",
            "(see https://t.me/ana_b)" to "https://t.me/ana_b",
            "here: https://t.me/ana_b)." to "https://t.me/ana_b",
            "\"https://wa.me/15551234567\"" to "https://wa.me/15551234567",
            "“https://wa.me/15551234567”," to "https://wa.me/15551234567",
            "call wa.me/15551234567?" to "wa.me/15551234567",
            "[dm](https://discord.com/channels/@me/123456789012345678)" to "https://discord.com/channels/@me/123456789012345678",
            "server:discord.com/channels/1/2;" to "discord.com/channels/1/2",
            "app link discord://-/channels/@me/123456789012345678]" to "discord://-/channels/@me/123456789012345678",
            "text me https://signal.me/#p/+15555550100." to "https://signal.me/#p/+15555550100",
            "user https://signal.me/#eu/abcdEFGH_-12345678!" to "https://signal.me/#eu/abcdEFGH_-12345678",
            "open:tg://resolve?domain=ana_b}" to "tg://resolve?domain=ana_b",
            "first https://example.com/x then t.me/ana_b" to "t.me/ana_b",
            "line one\nhttps://t.me/ana_b\nline three" to "https://t.me/ana_b",
            // A letter whose lowercase is longer than itself, before the link.
            "İ https://t.me/ana_b" to "https://t.me/ana_b",
            "İİİ HTTPS://T.ME/ana_b" to "HTTPS://T.ME/ana_b",
        )
        for ((text, link) in cases) assertEquals(text, link, findChatLink(text))
        // A host inside a longer name is not that host.
        assertNull(findChatLink("notwa.me/15551234567 and evilt.me/ana_b"))
        assertNull(findChatLink("https://t.me/ana_b/extra"))
        // Cut short by a bracket or quote inside it, a link could name someone else: not taken.
        assertNull(findChatLink("call wa.me/1555123)4567 now"))
        assertNull(findChatLink("https://wa.me/15551234567\"89"))
        assertNull(findChatLink("https://t.me/ana_b]extra"))
        // A cut-short link is passed over for a whole one later in the text.
        assertEquals("https://t.me/ana_b", findChatLink("wa.me/1555123)4567 or https://t.me/ana_b"))
        assertNull(findChatLink(""))
    }

    @Test
    fun aLinkPrintsNothingOfItsAddress() {
        val link = ChatLink("c1", "ana", "telegram", "https://t.me/ana_b")
        assertFalse(link.toString().contains("ana_b"))
        assertFalse(link.target.toString().contains("ana_b"))
        assertFalse(readChatLink(link.address).toString().contains("ana_b"))
    }

    private val ana = ChatLink("c1", "ana", "telegram", "https://t.me/ana_b")
    private val pin = chatPin(ana)

    @Test
    fun aPinOpensInWhicheverOfItsAppsPackagesIsInstalledAndOn() {
        val presence = mapOf("org.telegram.messenger" to AppPresence.Missing, "org.telegram.messenger.web" to AppPresence.Ready)
        val state = chatPinState(pin, listOf(ana), unreadable = false) { presence.getValue(it) }
        assertEquals(ChatPinState.Ready(ana, ana.target!!, "org.telegram.messenger.web"), state)
        assertNull(chatPinLine(state, "telegram"))
    }

    @Test
    fun aPinOpensInThePackageItsLinkWasAddedFromWhileThatOneIsOn() {
        val chat = ChatLink("w1", "ana", "whatsapp", "https://wa.me/15555550100", pkg = "com.whatsapp.w4b")
        val both = chatPinState(chatPin(chat), listOf(chat), false) { AppPresence.Ready }
        assertEquals("com.whatsapp.w4b", (both as ChatPinState.Ready).pkg)
        val onlyPersonal = chatPinState(chatPin(chat), listOf(chat), false) { if (it == "com.whatsapp") AppPresence.Ready else AppPresence.Missing }
        assertEquals("com.whatsapp", (onlyPersonal as ChatPinState.Ready).pkg)
    }

    @Test
    fun aPinThatCannotOpenSaysWhy() {
        val missing = { _: String -> AppPresence.Missing }
        assertEquals(ChatPinState.Reading, chatPinState(pin, null, false, missing))
        assertEquals(ChatPinState.Unreadable, chatPinState(pin, null, true, missing))
        assertEquals(ChatPinState.Gone, chatPinState(pin, emptyList(), false) { AppPresence.Ready })
        // A saved link this version no longer reads, or that names another app, is gone too.
        assertEquals(ChatPinState.Gone, chatPinState(pin, listOf(ana.copy(address = "https://wa.me/15555550100")), false) { AppPresence.Ready })
        assertEquals(ChatPinState.AppGone, chatPinState(pin, listOf(ana), false, missing))
        val off = chatPinState(pin, listOf(ana), false) { if (it == "org.telegram.messenger") AppPresence.Off else AppPresence.Missing }
        assertEquals(ChatPinState.AppOff, off)
        assertEquals("hold to remove: telegram is not installed", chatPinLine(ChatPinState.AppGone, "telegram"))
        assertEquals("opens once telegram is turned on again", chatPinLine(off, "telegram"))
        assertEquals("hold to remove: this link is no longer saved", chatPinLine(ChatPinState.Gone, "telegram"))
        assertTrue(chatPinLine(ChatPinState.Unreadable, "telegram")!!.contains("could not be read"))
    }

    @Test
    fun everyAppIsFoundByEachOfItsPackages() {
        assertEquals(ChatApp.WhatsApp, ChatApp.byPackage("com.whatsapp.w4b"))
        assertEquals(ChatApp.Discord, ChatApp.byId("discord"))
        assertNull(ChatApp.byPackage("com.example"))
        assertEquals(Pin.ChatLink("c1", "ana", "telegram"), pin)
        assertEquals("ana · discord", chatTitle("ana", "discord"))
    }
}
