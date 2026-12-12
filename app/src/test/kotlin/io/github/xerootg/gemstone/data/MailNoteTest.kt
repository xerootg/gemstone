package io.github.xerootg.gemstone.data

import android.app.Application
import android.app.Notification
import io.github.xerootg.gemstone.email.mailCounts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** What is read off a real notification for the email page, in the shapes the mail apps post. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class MailNoteTest {
    private fun notification(
        channel: String,
        account: String?,
        category: String? = Notification.CATEGORY_EMAIL,
        summary: Boolean = false,
        number: Int = 0,
    ): Notification = Notification.Builder(RuntimeEnvironment.getApplication(), channel)
        .setContentTitle("a sender")
        .setContentText("a subject")
        .setSubText(account)
        .setCategory(category)
        .setGroup("group")
        .setGroupSummary(summary)
        .setNumber(number)
        .build()

    private fun read(pkg: String, n: Notification, ongoing: Boolean = false) = mailNoteOf(pkg, n, ongoing) { "$pkg#0" }

    @Test
    fun k9sSinglesAndSummaryCountAsTheAppsOwnNumber() {
        val pkg = "com.fsck.k9"
        val id = "6f1d0c52-8a3e-4b7a-9c1e-2d4f5a6b7c8d"
        val channel = "messages_channel_$id"
        val notes = List(9) { read(pkg, notification(channel, "personal"))!! } +
            read(pkg, notification(channel, "personal", summary = true, number = 7))!!
        assertEquals(true, notes.last().summary)
        assertEquals(7, notes.last().number)
        // Counted by the account's id in its channel, with the name it shows beside it.
        assertEquals(mapOf(id to 12), mailCounts(notes).getValue(pkg).byAccount)
        assertEquals(mapOf(id to "personal"), mailCounts(notes).getValue(pkg).names)
    }

    @Test
    fun gmailAndProtonNameTheAccountOverTheTitle() {
        val gmail = read("com.google.android.gm", notification("mail", "sam@example.com", category = null))!!
        assertEquals("sam@example.com", gmail.account)
        assertNull(gmail.category)
        val proton = read("ch.protonmail.android", notification("v7_email_channel_id", "me@proton.me", category = null))!!
        assertEquals("v7_email_channel_id", proton.channel)
        assertEquals(mapOf("me@proton.me" to 1), mailCounts(listOf(proton)).getValue("ch.protonmail.android").byAccount)
    }

    @Test
    fun anAppOutsideTheMailAppsIsReadOnlyWhenItMarksMail() {
        assertNull(read("org.example.chat", notification("c", "x", category = Notification.CATEGORY_MESSAGE)))
        assertEquals("org.example.mail#0", read("org.example.mail", notification("c", null))!!.owner)
    }

    @Test
    fun anOngoingOneIsKeptAsOngoingSoItIsNeverCounted() {
        val checking = read("com.fsck.k9", notification("messages_channel_x", "personal"), ongoing = true)!!
        assertEquals(true, checking.ongoing)
        assertEquals(emptyMap<String, Any>(), mailCounts(listOf(checking)))
    }
}
