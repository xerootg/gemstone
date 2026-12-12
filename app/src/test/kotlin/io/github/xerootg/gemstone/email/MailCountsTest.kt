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
    private val uuidA = "6f1d0c52-8a3e-4b7a-9c1e-2d4f5a6b7c8d"
    private val uuidB = "0b7c2e14-3f5a-4d6e-8a9b-1c2d3e4f5a6b"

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
        val channel = MailApp.K9_MAIL_CHANNEL + uuidA
        val single = listOf(note(k9, "personal", channel = channel, summary = true))
        assertEquals(mapOf(uuidA to 1), mailCounts(single).getValue("com.fsck.k9").byAccount)

        // Up to five new: each shown one by one, the summary carrying no number.
        val few = List(4) { note(k9, "personal", channel = channel) } + note(k9, "personal", channel = channel, summary = true)
        assertEquals(mapOf(uuidA to 4), mailCounts(few).getValue("com.fsck.k9").byAccount)

        // Seven new: seven shown one by one, the summary's number the two past its five lines.
        val seven = List(7) { note(k9, "personal", channel = channel) } + note(k9, "personal", channel = channel, summary = true, number = 2)
        assertEquals(mapOf(uuidA to 7), mailCounts(seven).getValue("com.fsck.k9").byAccount)

        // Twelve new: only nine kept up one by one, the summary's number seven.
        val twelve = List(9) { note(k9, "personal", channel = channel) } + note(k9, "personal", channel = channel, summary = true, number = 7)
        assertEquals(mapOf(uuidA to 12), mailCounts(twelve).getValue("com.fsck.k9").byAccount)
    }

    @Test
    fun k9AndThunderbirdLeaveOutCheckingAndOtherChannels() {
        val notes = listOf(
            note(thunderbird, "fastmail", category = null, channel = MailApp.K9_MAIL_CHANNEL + uuidB),
            note(thunderbird, "fastmail", category = null, channel = "miscellaneous_channel_$uuidB"),
            note(thunderbird, "fastmail", channel = MailApp.K9_MAIL_CHANNEL + uuidB, ongoing = true),
        )
        assertEquals(mapOf(uuidB to 1), mailCounts(notes).getValue("net.thunderbird.android").byAccount)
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
        assertTrue(counts.byAccount.isEmpty() && counts.byName.isEmpty())
        assertEquals(2, counts.unnamed)
    }

    @Test
    fun theAccountsFoundAreEachNamedOnceAsTheAppFirstGaveThem() {
        val notes = listOf(
            note(gmail, " sam@example.com "),
            note(gmail, "SAM@example.com"),
            note(k9, "personal", channel = MailApp.K9_MAIL_CHANNEL + uuidA),
            note(proton, "me@proton.me", category = null, channel = "login_channel"),
            note(gmail, null),
        )
        assertEquals(
            listOf(FoundAccount("com.google.android.gm", "sam@example.com", "sam@example.com"), FoundAccount("com.fsck.k9", "personal", uuidA)),
            namedAccounts(notes),
        )
    }

    @Test
    fun anotherAppsLineAboveTheTitleIsCountedButNeverFoundAsAnAccount() {
        val other = "org.example.mail#0"
        val notes = listOf(note(other, "Inbox"), note(other, "a sender"))
        assertTrue(namedAccounts(notes).isEmpty())
        assertEquals(2, mailCounts(notes).getValue("org.example.mail").total)
    }

    @Test
    fun twoK9AccountsSharingANameAreCountedApartByTheirChannels() {
        val notes = List(7) { note(k9, "personal", channel = MailApp.K9_MAIL_CHANNEL + uuidA) } +
            note(k9, "personal", channel = MailApp.K9_MAIL_CHANNEL + uuidA, summary = true, number = 2) +
            List(7) { note(k9, "Personal", channel = MailApp.K9_MAIL_CHANNEL + uuidB) } +
            note(k9, "Personal", channel = MailApp.K9_MAIL_CHANNEL + uuidB, summary = true, number = 2)
        val counts = mailCounts(notes).getValue("com.fsck.k9")
        assertEquals(mapOf(uuidA to 7, uuidB to 7), counts.byAccount)
        assertEquals(14, counts.total)
        assertEquals(mapOf(uuidA to "personal", uuidB to "personal"), counts.names)
        // Both found, each by its own id, though they share a name.
        assertEquals(listOf(uuidA, uuidB), namedAccounts(notes).map { it.ref })
    }

    @Test
    fun aChannelsVersionAfterTheIdStillNamesTheAccount() {
        assertEquals(uuidA, MailApp.k9ChannelAccount(MailApp.K9_MAIL_CHANNEL + uuidA + "_2"))
        assertNull(MailApp.k9ChannelAccount(MailApp.K9_MAIL_CHANNEL + "uuid-1"))
        assertNull(MailApp.k9ChannelAccount("miscellaneous_channel_$uuidA"))
        // Without an id in its channel, a K-9 notification is told by the name it shows.
        val loose = mailCounts(listOf(note(k9, "personal", channel = null))).getValue("com.fsck.k9")
        assertEquals(mapOf("personal" to 1), loose.byName)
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
