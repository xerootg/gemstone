package io.github.xerootg.gemstone.messaging

import io.github.xerootg.gemstone.data.Message
import io.github.xerootg.gemstone.data.MessageNote
import io.github.xerootg.gemstone.data.ordinaryNote
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class MessagingLogicTest {
    private fun note(
        key: String,
        owner: String = "chat.app#0",
        shortcut: String? = null,
        title: String = "Sam",
        group: Boolean = false,
        messages: List<Message> = listOf(Message("Sam", "hi", 100)),
        time: Long = messages.maxOf { it.time },
        canReply: Boolean = false,
        canMarkRead: Boolean = false,
    ) = MessageNote(key, owner, shortcut, title, group, messages, time, canReply, canMarkRead)

    private val chat = setOf("chat.app#0")

    @Test
    fun notificationsOfOneConversationBecomeOne() {
        val a = note("a", shortcut = "sam", messages = listOf(Message("Sam", "hi", 100), Message("Sam", "there?", 200)))
        // An update repeats the earlier message; it is shown once, in time order.
        val b = note("b", shortcut = "sam", messages = listOf(Message("Sam", "there?", 200), Message(null, "yes", 300)))
        val result = conversationsOf(listOf(b, a), chat)
        assertEquals(1, result.size)
        assertEquals(listOf("hi", "there?", "yes"), result.single().messages.map { it.text })
        assertEquals("b", result.single().openKey)
    }

    @Test
    fun appsAndUsersAreNeverMerged() {
        val notes = listOf(
            note("a", owner = "chat.app#0", shortcut = "sam"),
            note("b", owner = "chat.app#10", shortcut = "sam"),
            note("c", owner = "other.app#0", shortcut = "sam"),
        )
        val all = setOf("chat.app#0", "chat.app#10", "other.app#0")
        assertEquals(3, conversationsOf(notes, all).size)
    }

    @Test
    fun withoutAConversationIdEachNotificationStandsAlone() {
        // Two people with the same name in the same app stay apart.
        val result = conversationsOf(listOf(note("a"), note("b")), chat)
        assertEquals(2, result.size)
    }

    @Test
    fun onlyChosenAppsAreListed() {
        val notes = listOf(note("a"), note("b", owner = "other.app#0"))
        assertEquals(listOf("a"), conversationsOf(notes, chat).map { it.openKey })
        assertEquals(emptyList<Conversation>(), conversationsOf(notes, emptySet()))
    }

    @Test
    fun newestConversationComesFirst() {
        val notes = listOf(
            note("old", shortcut = "1", messages = listOf(Message("A", "x", 100))),
            note("new", shortcut = "2", messages = listOf(Message("B", "y", 500))),
            note("mid", shortcut = "3", messages = listOf(Message("C", "z", 300))),
        )
        assertEquals(listOf("new", "mid", "old"), conversationsOf(notes, chat).map { it.openKey })
    }

    @Test
    fun actionsComeFromTheNewestNotificationThatOffersThem() {
        val older = note("older", shortcut = "s", messages = listOf(Message("S", "a", 100)), canReply = true, canMarkRead = true)
        val newer = note("newer", shortcut = "s", messages = listOf(Message("S", "b", 200)))
        val result = conversationsOf(listOf(older, newer), chat).single()
        assertEquals("newer", result.openKey)
        assertEquals("older", result.replyKey)
        assertEquals("older", result.markReadKey)
        assertNull(conversationsOf(listOf(newer), chat).single().replyKey)
    }

    @Test
    fun latestLineNamesTheWriterOnlyWhereNeeded() {
        val one = conversationsOf(listOf(note("a", messages = listOf(Message("Sam", "hello", 1)))), chat).single()
        assertEquals("hello", latestLine(one))
        val mine = conversationsOf(listOf(note("a", messages = listOf(Message(null, "on my way", 1)))), chat).single()
        assertEquals("you: on my way", latestLine(mine))
        val group = conversationsOf(listOf(note("a", group = true, messages = listOf(Message("Ana", "lunch?", 1)))), chat).single()
        assertEquals("Ana: lunch?", latestLine(group))
    }

    @Test
    fun suggestionsAreTheTextAppAndAppsSeenPostingMessages() {
        val installed = listOf("sms.app#0", "chat.app#0", "game.app#0", "sms.app#10")
        // The work profile's copy of the text app (#10) is not the owner's default.
        assertEquals(
            setOf("sms.app#0", "chat.app#0"),
            suggestedApps(installed, smsOwner = "sms.app#0", posters = setOf("chat.app#0", "gone.app#0")),
        )
        // Unless it is seen posting a message itself.
        assertEquals(setOf("sms.app#0", "sms.app#10"), suggestedApps(installed, smsOwner = "sms.app#0", posters = setOf("sms.app#10")))
        // No default text app and nothing seen: nothing is suggested.
        assertEquals(emptySet<String>(), suggestedApps(installed, smsOwner = null, posters = emptySet()))
    }

    @Test
    fun theFirstChangeStartsFromTheSuggestions() {
        val suggested = setOf("sms.app#0", "chat.app#0")
        assertEquals(setOf("sms.app#0"), toggledApps(null, suggested, "chat.app#0", on = false))
        assertEquals(setOf("sms.app#0", "chat.app#0", "x#0"), toggledApps(null, suggested, "x#0", on = true))
        // Once chosen, suggestions no longer matter.
        assertEquals(setOf("x#0"), toggledApps(emptySet(), suggested, "x#0", on = true))
    }

    @Test
    fun homeLineSaysHowManyInWords() {
        assertNull(newConversationsLine(0))
        assertEquals("one new conversation", newConversationsLine(1))
        assertEquals("three new conversations", newConversationsLine(3))
        assertEquals("twelve new conversations", newConversationsLine(12))
        assertEquals("13 new conversations", newConversationsLine(13))
    }

    @Test
    fun chooserLineSaysWhetherAppsAreChosenOrSuggested() {
        assertEquals("suggested: Texts, Chat; tap to choose", chooserLine(saved = false, chosen = listOf("Texts", "Chat")))
        assertEquals("tap to choose the apps you message with", chooserLine(saved = false, chosen = emptyList()))
        assertEquals("two chosen: Chat, Talk", chooserLine(saved = true, chosen = listOf("Chat", "Talk")))
        assertEquals("none chosen; tap to choose", chooserLine(saved = true, chosen = emptyList()))
    }

    @Test
    fun equalTimesKeepAFixedOrder() {
        // Two conversations with the same time: by id, the same way on every update.
        val result = conversationsOf(listOf(note("b"), note("a")), chat)
        assertEquals(listOf("a", "b"), result.map { it.openKey })
        // Two notifications of one conversation with the same time: the lower key leads.
        val one = conversationsOf(listOf(note("y", shortcut = "sam", canReply = true), note("x", shortcut = "sam", canReply = true)), chat)
        assertEquals("x", one.single().openKey)
        assertEquals("x", one.single().replyKey)
    }

    @Test
    fun aReusedNotificationForSomeoneElseIsNotTheSameConversation() {
        // The app reuses one notification, so the key and the id stay while the person changes.
        val sam = conversationsOf(listOf(note("k", title = "Sam")), chat).single()
        val alex = conversationsOf(listOf(note("k", title = "Alex", messages = listOf(Message("Alex", "yo", 200)))), chat).single()
        assertEquals(sam.id, alex.id)
        assertSame(sam, stillOpenFor(sam, "Sam"))
        assertNull(stillOpenFor(alex, "Sam"))
        assertNull(stillOpenFor(null, "Sam"))
    }

    @Test
    fun aConversationTheAppFiledSurvivesARename() {
        val renamed = conversationsOf(listOf(note("k", shortcut = "family", title = "Family trip")), chat).single()
        assertNotNull(stillOpenFor(renamed, "Family"))
    }

    @Test
    fun anActionGoesToThePersonThePageWasOpenedFor() {
        val sam = note("k", title = "Sam", canReply = true)
        val opened = conversationsOf(listOf(sam), chat).single()
        assertTrue(noteIsFor(sam, opened.id, opened.title))
    }

    @Test
    fun anActionIsRefusedWhenTheAppMovedItsNotificationOntoSomeoneElse() {
        val opened = conversationsOf(listOf(note("k", title = "Sam", canReply = true)), chat).single()
        // The same notification key, now carrying another person's message.
        val alex = note("k", title = "Alex", messages = listOf(Message("Alex", "yo", 200)), canReply = true)
        assertFalse(noteIsFor(alex, opened.id, opened.title))
        // A different conversation altogether is refused too.
        assertFalse(noteIsFor(note("other", title = "Sam"), opened.id, opened.title))
    }

    @Test
    fun anActionStillGoesToAConversationTheAppFiledAfterARename() {
        val opened = conversationsOf(listOf(note("k", shortcut = "family", title = "Family", canReply = true)), chat).single()
        val renamed = note("k", shortcut = "family", title = "Family trip", canReply = true)
        assertTrue(noteIsFor(renamed, opened.id, opened.title))
    }

    @Test
    fun messageKeysAreUniqueAndStayWithTheirMessage() {
        val a = Message("Sam", "hi", 100)
        val b = Message(null, "hi", 100)
        val c = Message("Sam", "later", 300)
        val before = messageKeys(listOf(a, b))
        val after = messageKeys(listOf(b, c))
        // b keeps its key when a drops off the front and c arrives at the end.
        assertEquals(before[1], after[0])
        assertEquals(3, (before + after).toSet().size)
        // The same message twice still gets two keys.
        assertEquals(2, messageKeys(listOf(a, a)).toSet().size)
    }

    // An ordinary notification, as the reader hands it over, from the assistant app.
    private fun ordinary(
        key: String,
        owner: String = "assistant.app#0",
        title: String = "Reminder",
        text: String = "Stand up and stretch",
        ongoing: Boolean = false,
    ) = ordinaryNote(key, owner, title, text, 100, ongoing, summary = false, playback = false, canReply = false, canMarkRead = false)

    @Test
    fun aChosenAppsOrdinaryNotificationIsListed() {
        val result = conversationsOf(listOfNotNull(ordinary("a")), setOf("assistant.app#0")).single()
        assertEquals("Reminder", result.title)
        assertEquals("Stand up and stretch", latestLine(result))
        assertEquals("a", result.openKey)
        assertFalse(result.group)
    }

    @Test
    fun aSuggestedAppsOrdinaryNotificationWaitsForAChoice() {
        // Before the owner chooses, a suggested app's messages are listed but its ordinary
        // notifications are not.
        val suggested = setOf("assistant.app#0")
        val notes = listOfNotNull(ordinary("a"), note("m", owner = "assistant.app#0"))
        assertEquals(listOf("m"), conversationsOf(notes, suggested, ordinaryFrom = emptySet()).map { it.openKey })
    }

    @Test
    fun anOrdinaryNotificationFromAnAppNotChosenIsNotListed() {
        assertEquals(emptyList<Conversation>(), conversationsOf(listOfNotNull(ordinary("a")), chat))
    }

    @Test
    fun ongoingSummariesPlaybackAndEmptyNotificationsAreNotEntries() {
        assertNull(ordinary("a", ongoing = true))
        assertNull(ordinaryNote("b", "assistant.app#0", "t", "x", 1, ongoing = false, summary = true, playback = false, canReply = false, canMarkRead = false))
        assertNull(ordinaryNote("c", "assistant.app#0", "t", "x", 1, ongoing = false, summary = false, playback = true, canReply = false, canMarkRead = false))
        assertNull(ordinary("d", title = " ", text = ""))
        // A title or a text alone is enough.
        assertNotNull(ordinary("e", text = ""))
        assertNotNull(ordinary("f", title = ""))
    }

    @Test
    fun twoOrdinaryNotificationsFromOneAppAreTwoEntries() {
        val result = conversationsOf(listOfNotNull(ordinary("a"), ordinary("b")), setOf("assistant.app#0"))
        assertEquals(setOf("a", "b"), result.map { it.openKey }.toSet())
    }

    @Test
    fun chatStyleNotificationsBesideOrdinaryOnesGroupAsBefore() {
        val a = note("a", shortcut = "sam", messages = listOf(Message("Sam", "hi", 100)))
        val b = note("b", shortcut = "sam", messages = listOf(Message("Sam", "there?", 200)))
        val other = ordinary("c", owner = "chat.app#0")
        val result = conversationsOf(listOfNotNull(a, b, other), chat)
        assertEquals(2, result.size)
        val sam = result.single { it.filed }
        assertEquals(listOf("hi", "there?"), sam.messages.map { it.text })
        assertEquals("b", sam.openKey)
    }

    @Test
    fun anOrdinaryNotificationIsKnownByItsNameAtSendTime() {
        val note = ordinary("a")!!
        val id = conversationId(note)
        assertTrue(noteIsFor(note, id, "Reminder"))
        // The app moved the notification onto something else: replies must not reach it.
        assertFalse(noteIsFor(ordinary("a", title = "Other")!!, id, "Reminder"))
    }

    @Test
    fun openButtonWorksThroughTheNotificationWithoutTheApp() {
        // A live notification opens itself, so a missing launcher entry does not grey the button.
        val live = openButton(live = true, installed = false, appsKnown = true)
        assertTrue(live.enabled)
        assertNull(live.why)
        val early = openButton(live = true, installed = false, appsKnown = false)
        assertTrue(early.enabled)
        assertNull(early.why)
    }

    @Test
    fun openButtonGreysOnlyWhenNeitherWayIsLeft() {
        assertTrue(openButton(live = false, installed = true, appsKnown = true).enabled)
        val gone = openButton(live = false, installed = false, appsKnown = true)
        assertFalse(gone.enabled)
        assertEquals("the app is no longer installed", gone.why)
        // Before the apps list is read, an app not found is not yet an app gone.
        val unknown = openButton(live = false, installed = false, appsKnown = false)
        assertFalse(unknown.enabled)
        assertNull(unknown.why)
    }
}
