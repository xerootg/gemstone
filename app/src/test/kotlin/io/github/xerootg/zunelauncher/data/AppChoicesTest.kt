package io.github.xerootg.zunelauncher.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppChoicesTest {
    private val maps = "com.example.maps/com.example.maps.Main#0"
    private val workMaps = "com.example.maps/com.example.maps.Main#10"

    @Test
    fun preferencesFromBeforeLoadCleanly() {
        // What the previous version stored: settings and lists, and none of the new keys.
        val stored = mapOf("theme" to "dark", "pins" to "app|$maps\ncontact|abc|4|Ann", "recents" to maps)
        assertEquals(emptyMap<String, String>(), AppChoices.names(stored))
        assertEquals(emptySet<String>(), AppChoices.hidden(stored))
        assertEquals(listOf(Pin.App(maps), Pin.Contact("abc", 4, "Ann")), (stored["pins"] as String).split('\n').map(Pin::decode))
    }

    @Test
    fun namesAndHiddenAppsRoundTrip() {
        val names = mapOf(maps to "maps | walking", workMaps to "work maps")
        assertEquals(names, AppChoices.names(mapOf(AppChoices.KEY_NAMES to AppChoices.encodeNames(names))))
        val hidden = setOf(maps, workMaps)
        assertEquals(hidden, AppChoices.hidden(mapOf(AppChoices.KEY_HIDDEN to AppChoices.encodeHidden(hidden))))
    }

    @Test
    fun aDamagedOrWrongKindOfValueReadsAsNothing() {
        assertEquals(emptyMap<String, String>(), AppChoices.names(mapOf(AppChoices.KEY_NAMES to 3)))
        assertEquals(mapOf(maps to "m"), AppChoices.names(mapOf(AppChoices.KEY_NAMES to "no separator\n|nameless\n$workMaps| \n$maps|m")))
        assertEquals(emptySet<String>(), AppChoices.hidden(mapOf(AppChoices.KEY_HIDDEN to true)))
    }

    @Test
    fun aTypedNameIsKeptOnOneLine() {
        assertEquals("bus times", AppChoices.cleanName("  bus\n  times\t", "OneBusAway"))
        assertEquals("", AppChoices.cleanName("   ", "OneBusAway"))
        // The app's own name typed back is no name of the launcher's own.
        assertEquals("", AppChoices.cleanName("OneBusAway ", "OneBusAway"))
        // An app's own name left as it was is its own, however it is spaced or however long.
        assertEquals("", AppChoices.cleanName("My  App", "My  App"))
        assertEquals("", AppChoices.cleanName("n".repeat(200), "n".repeat(200)))
        assertEquals(AppChoices.MAX_NAME, AppChoices.cleanName("b".repeat(200), "OneBusAway").length)
        // Cut short, a name never ends in half of an emoji.
        assertEquals("b".repeat(AppChoices.MAX_NAME - 1), AppChoices.cleanName("b".repeat(AppChoices.MAX_NAME - 1) + "\uD83D\uDE8C", "OneBusAway"))
    }

    @Test
    fun forgettingAnAppMatchesItsPackageAndProfileOnly() {
        assertTrue(AppChoices.belongsTo(maps, "com.example.maps", 0))
        assertFalse(AppChoices.belongsTo(workMaps, "com.example.maps", 0))
        assertFalse(AppChoices.belongsTo("com.example.mapsplus/a.Main#0", "com.example.maps", 0))
        assertFalse(AppChoices.belongsTo("com.example.maps/a.Main#100", "com.example.maps", 0))
    }

    @Test
    fun pinnedShortcutsRoundTrip() {
        val pin = Pin.Shortcut(maps, "route|home\nnow", "home | 50% off")
        assertEquals(pin, Pin.decode(pin.encoded))
        assertFalse(pin.encoded.contains('\n'))
        // The same shortcut under a label the app has since changed is the same pin.
        assertEquals(pin.identity, pin.copy(label = "home").identity)
        // The system knows a shortcut by package, profile and id, whichever activity lists it.
        assertEquals(pin.identity, pin.copy(appKey = "com.example.maps/a.Other#0").identity)
        assertNotEquals(pin.identity, pin.copy(appKey = workMaps).identity)
        assertNull(Pin.decode("shortcut|$maps||label"))
        assertNull(Pin.decode("shortcut|$maps"))
        // An app key that names no profile could never be reached.
        assertNull(Pin.decode("shortcut|com.example.maps/.Main|home|home"))
        assertNull(Pin.decode("future|something"))
    }

    @Test
    fun theSystemIsToldEveryShortcutKeptForTheAppHomesAndChosenAlike() {
        val home = listOf(Pin.Shortcut(maps, "home-1", "a"), Pin.Shortcut(workMaps, "work-1", "b"), Pin.Shortcut("other/x.Main#0", "o", "c"))
        val chosen = listOf(maps to "session-2", maps to "home-1", workMaps to "work-2")
        assertEquals(listOf("home-1", "session-2"), AppChoices.keptShortcuts(maps, home, chosen))
        assertEquals(listOf("work-1", "work-2"), AppChoices.keptShortcuts(workMaps, home, chosen))
        // None chosen any more: home's alone, so a shortcut no longer chosen is let go.
        assertEquals(listOf("home-1"), AppChoices.keptShortcuts(maps, home, emptyList()))
    }
}
