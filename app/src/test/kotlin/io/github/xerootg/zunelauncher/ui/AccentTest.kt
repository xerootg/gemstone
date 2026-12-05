package io.github.xerootg.zunelauncher.ui

import io.github.xerootg.zunelauncher.data.AccentSetting
import org.junit.Assert.assertEquals
import org.junit.Test

class AccentTest {
    private val fixed = listOf("magenta", "orange", "green")
    private val system = SystemAccent(onDark = "light tone", onLight = "dark tone")

    @Test
    fun aFixedColourIsUsedWhateverTheSystemGives() {
        assertEquals("orange", resolveAccent(AccentSetting(1, followsSystem = false), fixed, system, dark = true))
        assertEquals("orange", resolveAccent(AccentSetting(4, followsSystem = false), fixed, null, dark = false))
    }

    @Test
    fun followingTheSystemTakesTheToneForTheBackground() {
        val setting = AccentSetting(0, followsSystem = true)
        assertEquals("light tone", resolveAccent(setting, fixed, system, dark = true))
        assertEquals("dark tone", resolveAccent(setting, fixed, system, dark = false))
    }

    @Test
    fun withoutASystemAccentTheKeptColourStandsIn() {
        assertEquals("green", resolveAccent(AccentSetting(2, followsSystem = true), fixed, null, dark = true))
        assertEquals("magenta", resolveAccent(AccentSetting(3, followsSystem = true), fixed, null, dark = false))
    }
}
