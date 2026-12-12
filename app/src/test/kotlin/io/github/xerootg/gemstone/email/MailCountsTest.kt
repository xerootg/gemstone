package io.github.xerootg.gemstone.email

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** New mail counted from each app's notifications, in the shape each app posts them. */
class MailCountsTest {
    private val gmail = "com.google.android.gm#0"
    private val k9 = "com.fsck.k9#0"
    private val thunderbird = "net.thunderbird.android#0"
    private val proton = "ch.protonmail.android#0"

    private fun note(
        owner: String,
        account: String?,
        category: String? = EMAIL_CATEGORY,
        channel: String? = null,
        summary: Boolean = false,
        number: Int = 0,
        ongoing: Boolean = false,
    ) = MailNote(owner, account, category, channel, summary, number, ongoing)

    @Test
    fun gmailCountsEachMessageByTheAddressOverItsTitleAndNotItsSummaries() {
        val notes = listOf(
            note(gmail, "sam@example.com"),
            note(gmail, "sam@example.com"),
            note(gmail, "sam@example.com", summary = true, number = 2),
            note(gmail, "Work@Example.com"),
            note(gmail, "work@example.com", summary = true),
            // No category, but naming the account: still mail, as Gmail sometimes posts it.
            note(gmail, "work@example.com", category = null),
            // Neither marked as mail nor naming an account: something else Gmail says.
            note(gmail, null, category = null),
        )
        val counts = mailCounts(notes).getValue("com.google.android.gm")
        assertEquals(mapOf("sam@example.com" to 2, "work@example.com" to 2), counts.byAccount)
        assertEquals(0, counts.unnamed)
        assertEquals(4, counts.total)
    }

    @Test
    fun k9CountsALoneSummaryAsOneMessageAndAFullOneAsItsLinesAndItsNumber() {
        val channel = MailApp.K9_MAIL_CHANNEL + "uuid-1"
        val single = listOf(note(k9, "personal", channel = channel, summary = true))
        assertEquals(mapOf("personal" to 1), mailCounts(single).getValue("com.fsck.k9").byAccount)

        // Up to five new: each shown one by one, the summary carrying no number.
        val few = List(4) { note(k9, "personal", channel = channel) } + note(k9, "personal", channel = channel, summary = true)
        assertEquals(mapOf("personal" to 4), mailCounts(few).getValue("com.fsck.k9").byAccount)

        // Seven new: seven shown one by one, the summary's number the two past its five lines.
        val seven = List(7) { note(k9, "personal", channel = channel) } + note(k9, "personal", channel = channel, summary = true, number = 2)
        assertEquals(mapOf("personal" to 7), mailCounts(seven).getValue("com.fsck.k9").byAccount)

        // Twelve new: only nine kept up one by one, the summary's number seven.
        val twelve = List(9) { note(k9, "personal", channel = channel) } + note(k9, "personal", channel = channel, summary = true, number = 7)
        assertEquals(mapOf("personal" to 12), mailCounts(twelve).getValue("com.fsck.k9").byAccount)
    }

    @Test
    fun k9AndThunderbirdLeaveOutCheckingAndOtherChannels() {
        val notes = listOf(
            note(thunderbird, "fastmail", category = null, channel = MailApp.K9_MAIL_CHANNEL + "uuid-2"),
            note(thunderbird, "fastmail", category = null, channel = "miscellaneous_channel_uuid-2"),
            note(thunderbird, "fastmail", channel = MailApp.K9_MAIL_CHANNEL + "uuid-2", ongoing = true),
        )
        assertEquals(mapOf("fastmail" to 1), mailCounts(notes).getValue("net.thunderbird.android").byAccount)
    }

    @Test
    fun protonCountsItsMailChannelOnlyNeverItsSignInAlerts() {
        val notes = listOf(
            note(proton, "me@proton.me", category = null, channel = MailApp.PROTON_MAIL_CHANNEL),
            note(proton, "me@proton.me", category = null, channel = MailApp.PROTON_MAIL_CHANNEL, summary = true),
            note(proton, "me@proton.me", category = null, channel = "login_channel"),
        )
        assertEquals(mapOf("me@proton.me" to 1), mailCounts(notes).getValue("ch.protonmail.android").byAccount)
    }

    @Test
    fun anotherAppCountsWhatItMarksAsMailAndMailNamingNoAccountIsKeptApart() {
        val other = "org.example.mail#0"
        val notes = listOf(note(other, null), note(other, " "), note(other, null, category = "msg"))
        val counts = mailCounts(notes).getValue("org.example.mail")
        assertTrue(counts.byAccount.isEmpty())
        assertEquals(2, counts.unnamed)
    }

    @Test
    fun theAccountsFoundAreEachNamedOnceAsTheAppFirstGaveThem() {
        val notes = listOf(
            note(gmail, " sam@example.com "),
            note(gmail, "SAM@example.com"),
            note(k9, "personal", channel = MailApp.K9_MAIL_CHANNEL + "u"),
            note(proton, "me@proton.me", category = null, channel = "login_channel"),
            note(gmail, null),
        )
        assertEquals(listOf("com.google.android.gm" to "sam@example.com", "com.fsck.k9" to "personal"), namedAccounts(notes))
    }

    @Test
    fun anotherAppsLineAboveTheTitleIsCountedButNeverFoundAsAnAccount() {
        val other = "org.example.mail#0"
        val notes = listOf(note(other, "Inbox"), note(other, "a sender"))
        assertTrue(namedAccounts(notes).isEmpty())
        assertEquals(2, mailCounts(notes).getValue("org.example.mail").total)
    }

    @Test
    fun linesSayInWordsWhatIsNewSinceCleared() {
        assertEquals("nothing new since cleared", newSinceClearedLine(0))
        assertEquals("four new since cleared", newSinceClearedLine(4))
        assertNull(newMailLine(0))
        assertEquals("one new email", newMailLine(1))
        assertEquals("twelve new emails", newMailLine(12))
        assertEquals("13 new emails", newMailLine(13))
    }

    @Test
    fun anOngoingNotificationIsNeverMail() {
        assertFalse(isNewMail(note(gmail, "sam@example.com", ongoing = true)))
    }
}
