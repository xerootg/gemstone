package io.github.xerootg.gemstone.settings

import android.provider.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SystemSettingsTest {
    @Test
    fun homeScreenAndNotificationsOpenTheirSystemScreenWhateverTheState() {
        assertEquals(Settings.ACTION_HOME_SETTINGS, SystemSetting.HomeScreen.systemScreen)
        assertEquals(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS, SystemSetting.Notifications.systemScreen)
        // Contacts opens no screen of its own: a tap asks, or goes to this app's page.
        assertNull(SystemSetting.Contacts.systemScreen)
    }

    @Test
    fun contactsAsksUntilAllowedOrRefusedForGood() {
        // Never asked: the system's question.
        assertEquals(ContactsTap.Ask, contactsTap(granted = false, refused = false, rationale = false))
        // Refused once, and the system still shows its question.
        assertEquals(ContactsTap.Ask, contactsTap(granted = false, refused = true, rationale = true))
        // Refused for good: asking would show nothing, so this app's page in system settings.
        assertEquals(ContactsTap.AppSettings, contactsTap(granted = false, refused = true, rationale = false))
        // Allowed: that page is where access is taken back.
        for (refused in listOf(false, true)) {
            for (rationale in listOf(false, true)) {
                assertEquals(ContactsTap.AppSettings, contactsTap(granted = true, refused = refused, rationale = rationale))
            }
        }
    }

    @Test
    fun aRefusalCountsAndOneUnansweredQuestionIsForgiven() {
        // Refused: the system has reasons to offer, so the refusal is kept.
        assertTrue(refusedOnce(granted = false, rationale = true, askedBefore = false))
        // Allowed: nothing to keep, however often it was asked.
        assertFalse(refusedOnce(granted = true, rationale = false, askedBefore = true))
    }

    @Test
    fun aFirstDismissalAsksAgainAndASecondGoesToSettings() {
        // Dismissed the first time: no reasons and never asked before, so the next tap asks again.
        val first = refusedOnce(granted = false, rationale = false, askedBefore = false)
        assertFalse(first)
        assertEquals(ContactsTap.Ask, contactsTap(granted = false, refused = first, rationale = false))
        // Unanswered again (dismissed, or refused by the system without a question): settings.
        val second = refusedOnce(granted = false, rationale = false, askedBefore = true)
        assertTrue(second)
        assertEquals(ContactsTap.AppSettings, contactsTap(granted = false, refused = second, rationale = false))
    }

    @Test
    fun anInstallThatOnlyKeptAskingMarksAsksOnceBeforeSettings() {
        // Kept from before refusals were kept apart: asked, but nothing refused, so the tap asks.
        assertEquals(ContactsTap.Ask, contactsTap(granted = false, refused = false, rationale = false))
        // That ask comes back unanswered: it was asked before, so it now counts.
        assertTrue(refusedOnce(granted = false, rationale = false, askedBefore = true))
    }

    @Test
    fun everyRowSaysHowItStandsDifferentlyOnAndOff() {
        for (setting in SystemSetting.entries) {
            assertNotEquals(setting.line(true), setting.line(false))
        }
        assertEquals("this launcher is your home screen.", SystemSetting.HomeScreen.line(true))
        assertEquals("another app is your home screen.", SystemSetting.HomeScreen.line(false))
    }
}
