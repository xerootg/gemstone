package io.github.xerootg.zunelauncher.messaging

import io.github.xerootg.zunelauncher.data.Message
import io.github.xerootg.zunelauncher.data.MessageNote
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
        assertEquals(
            setOf("sms.app#0", "sms.app#10", "chat.app#0"),
            suggestedApps(installed, smsPackage = "sms.app", posters = setOf("chat.app#0", "gone.app#0")),
        )
        // No default text app and nothing seen: nothing is suggested.
        assertEquals(emptySet<String>(), suggestedApps(installed, smsPackage = null, posters = emptySet()))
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
    fun pickerLine() {
        assertEquals("on · suggested", pickerLine(on = true, suggested = true))
        assertEquals("off", pickerLine(on = false, suggested = false))
    }
}
