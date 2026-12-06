package io.github.xerootg.zunelauncher.settings

import android.provider.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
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
        assertEquals(ContactsTap.Ask, contactsTap(granted = false, asked = false, rationale = false))
        // Refused once, and the system still shows its question.
        assertEquals(ContactsTap.Ask, contactsTap(granted = false, asked = true, rationale = true))
        // Refused for good: asking would show nothing, so this app's page in system settings.
        assertEquals(ContactsTap.AppSettings, contactsTap(granted = false, asked = true, rationale = false))
        // Allowed: that page is where access is taken back.
        for (asked in listOf(false, true)) {
            for (rationale in listOf(false, true)) {
                assertEquals(ContactsTap.AppSettings, contactsTap(granted = true, asked = asked, rationale = rationale))
            }
        }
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
