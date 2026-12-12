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
    fun onlyARefusalTheSystemOffersReasonsForCounts() {
        // Refused: the system has reasons to offer, so the refusal is kept.
        assertTrue(refusedOnce(granted = false, rationale = true))
        // Dismissed without an answer: no reasons, so the next tap asks again.
        assertFalse(refusedOnce(granted = false, rationale = false))
        // Allowed: nothing to keep.
        assertFalse(refusedOnce(granted = true, rationale = false))
        // A dismissal leaves contacts asking, where a kept refusal and the system's silence would not.
        assertEquals(ContactsTap.Ask, contactsTap(granted = false, refused = refusedOnce(granted = false, rationale = false), rationale = false))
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
