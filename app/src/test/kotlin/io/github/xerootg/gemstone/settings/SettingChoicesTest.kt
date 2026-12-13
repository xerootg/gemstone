package io.github.xerootg.gemstone.settings

import io.github.xerootg.gemstone.Screen
import io.github.xerootg.gemstone.data.AccentPick
import io.github.xerootg.gemstone.data.SettingValues
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingChoicesTest {
    @Test
    fun everyStoredValueHasExactlyOneChoice() {
        for (choices in listOf(ThemeChoices, IconChoices, TransportChoices, TiltChoices)) {
            assertEquals(choices.size, choices.map { it.value }.toSet().size)
            assertEquals(choices.size, choices.map { it.label }.toSet().size)
        }
        // Whatever a stored theme reads as is on the page.
        for (stored in listOf(null, "system", "dark", "light", "sepia")) {
            val theme = SettingValues.read(mapOf("theme" to stored)).theme
            assertEquals(1, ThemeChoices.count { it.value == theme })
        }
    }

    @Test
    fun onAndOffSettingsAreTwoRows() {
        for (choices in listOf(IconChoices, TransportChoices, TiltChoices, EarPauseChoices, ScrobbleChoices)) {
            assertEquals(setOf(true, false), choices.map { it.value }.toSet())
        }
    }

    @Test
    fun accentFollowsTheSystemFirstThenTheColoursInOrder() {
        val choices = accentChoices(listOf("magenta", "orange", "green"))
        assertEquals(listOf("follows the system", "magenta", "orange", "green"), choices.map { it.label })
        assertEquals(listOf(AccentPick.System, AccentPick.Fixed(0), AccentPick.Fixed(1), AccentPick.Fixed(2)), choices.map { it.value })
    }

    @Test
    fun theCurrentAccentIsOneOfTheChoices() {
        val choices = accentChoices(listOf("a", "b", "c", "d", "e", "f"))
        for (stored in listOf(mapOf("accent" to 3), mapOf("accent" to 9), mapOf("accent" to 2, "accentSystem" to true))) {
            val current = SettingValues.read(stored).accent.pick(6, systemAvailable = true)
            assertTrue(choices.any { it.value == current })
        }
    }

    @Test
    fun theTopListNamesEverySettingInOrder() {
        assertEquals(
            listOf(
                "home screen", "theme", "accent", "typeface", "app icons", "hidden apps", "home sections", "now playing controls", "tilt",
                "contacts access", "notifications", "audio devices", "bluetooth", "wi-fi", "sound", "display", "youtube", "scrobbling", "storage", "automation", "conversations", "navigation apps", "media sources", "accounts",
                "backup", "updates", "about",
            ),
            SettingsEntries.map { it.name },
        )
        val opens = SettingsEntries.filterIsInstance<SettingsEntry.Opens>()
        assertEquals(Screen.Sources, opens.single { it.name == "media sources" }.screen)
        assertEquals(Screen.NavigationApps, opens.single { it.name == "navigation apps" }.screen)
        for (page in SettingPage.entries) {
            assertEquals(Screen.Setting(page), opens.single { it.name == page.title }.screen)
        }
        // Each system setting acts from the list, once, and has no page of its own.
        assertEquals(SystemSetting.entries.toList(), SettingsEntries.filterIsInstance<SettingsEntry.Acts>().map { it.setting })
        assertTrue(SettingPage.entries.none { page -> SystemSetting.entries.any { it.title == page.title } })
    }
}
