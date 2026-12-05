package io.github.xerootg.zunelauncher.data

import org.junit.Assert.assertEquals
import org.junit.Test

class SettingValuesTest {
    @Test
    fun nothingStoredReadsAsTheDefaults() {
        assertEquals(SettingValues(), SettingValues.read(emptyMap<String, Any>()))
        assertEquals(AccentPick.Fixed(0), SettingValues().accent.pick(6, systemAvailable = true))
    }

    @Test
    fun readsWhatThePreviousVersionStored() {
        // The keys and kinds of value written before the accent could follow the system.
        val stored = mapOf(
            "theme" to "light",
            "accent" to 3,
            "showIcons" to false,
            "transportAlways" to false,
            "tilt" to false,
            "pins" to "app|x",
        )
        val values = SettingValues.read(stored)
        assertEquals(SettingValues.THEME_LIGHT, values.theme)
        assertEquals(AccentSetting(3, followsSystem = false), values.accent)
        assertEquals(AccentPick.Fixed(3), values.accent.pick(6, systemAvailable = true))
        assertEquals(false, values.showIcons)
        assertEquals(false, values.transportAlways)
        assertEquals(false, values.tilt)
    }

    @Test
    fun theYouTubeMusicCatalogueIsOffUntilTurnedOn() {
        assertEquals(false, SettingValues().ytMusic)
        assertEquals(false, SettingValues.read(mapOf("ytMusic" to "yes")).ytMusic)
        assertEquals(true, SettingValues.read(mapOf("ytMusic" to true)).ytMusic)
    }

    @Test
    fun anUnknownThemeOrAWrongKindOfValueReadsAsTheDefault() {
        val values = SettingValues.read(mapOf("theme" to "sepia", "accent" to "blue", "tilt" to "yes"))
        assertEquals(SettingValues.THEME_SYSTEM, values.theme)
        assertEquals(0, values.accent.index)
        assertEquals(true, values.tilt)
    }

    @Test
    fun anAccentPastTheEndOfThePaletteWrapsRound() {
        // The previous version picked the colour by the stored index modulo the palette's size.
        assertEquals(AccentPick.Fixed(1), AccentSetting(7, followsSystem = false).pick(6, systemAvailable = true))
    }

    @Test
    fun followingTheSystemKeepsTheFixedColour() {
        val following = AccentSetting(4, followsSystem = false).with(AccentPick.System)
        assertEquals(AccentSetting(4, followsSystem = true), following)
        assertEquals(AccentPick.System, following.pick(6, systemAvailable = true))
        // Where the phone gives no system accent, the kept colour is the one in use.
        assertEquals(AccentPick.Fixed(4), following.pick(6, systemAvailable = false))
        assertEquals(AccentSetting(2, followsSystem = false), following.with(AccentPick.Fixed(2)))
    }

    @Test
    fun followingTheSystemIsReadBack() {
        val values = SettingValues.read(mapOf("accent" to 5, "accentSystem" to true))
        assertEquals(AccentSetting(5, followsSystem = true), values.accent)
    }
}
