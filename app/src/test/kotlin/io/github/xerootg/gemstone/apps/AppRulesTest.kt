package io.github.xerootg.gemstone.apps

import io.github.xerootg.gemstone.data.Pin
import io.github.xerootg.gemstone.ui.LetterRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppRulesTest {
    /** An app as the rules see it: its key, its own label, and the label shown. */
    private data class App(val key: String, val own: String, val shown: String = own)

    private val camera = App("com.example.camera/.Main#0", "Camera")
    private val maps = App("com.example.maps/.Main#0", "Maps")
    private val workMaps = App("com.example.maps/.Main#10", "Maps")
    private val bus = App("org.example.bus/.Main#0", "OneBusAway")

    private fun name(items: List<App>, names: Map<String, String>) =
        named(items, names, App::key, App::own) { app, shown -> app.copy(shown = shown) }

    @Test
    fun aRenamedAppTakesItsNewNameAndPlace() {
        val list = name(listOf(bus, camera, maps), mapOf(bus.key to "bus"))
        assertEquals(listOf("bus", "Camera", "Maps"), list.map { it.shown })
        // The app itself keeps its own label beside the new one.
        assertEquals("OneBusAway", list.first().own)
    }

    /** The apps list's rows as the apps screen builds them. */
    private fun rows(items: List<App>, query: String = "", hidden: Set<String> = emptySet()) =
        appRows(appsFor(items, query, hidden, App::key, App::shown), query.isNotBlank(), App::shown, App::key)

    @Test
    fun aRenamedAppFilesUnderItsNewNamesLetter() {
        val list = name(listOf(bus, camera, maps), mapOf(bus.key to "transit"))
        val grouped = rows(list)
        assertEquals(setOf("C", "M", "T"), grouped.letters)
        assertEquals(listOf("Camera", "Maps", "transit"), grouped.ordered.map { it.item.shown })
    }

    @Test
    fun symbolNamesShareOneGroupWhicheverSideOfTheLettersTheySort() {
        val vault = App("com.example.vault/.Main#0", "1Vault")
        // A digit sorts before the letters and an emoji after them; both are '#'.
        val list = name(listOf(bus, camera, vault), mapOf(bus.key to "\uD83D\uDE8C bus"))
        assertEquals(listOf("1Vault", "Camera", "\uD83D\uDE8C bus"), list.map { it.shown })
        val grouped = rows(list)
        val headers = grouped.rows.filterIsInstance<LetterRow.Header>().map { it.letter }
        assertEquals(listOf("#", "C"), headers)
        assertEquals(grouped.rows.size, grouped.rows.map { it.key }.toSet().size)
        assertEquals(listOf("1Vault", "\uD83D\uDE8C bus", "Camera"), grouped.ordered.map { it.item.shown })
    }

    @Test
    fun searchResultsHaveNoLetterMarkers() {
        val grouped = rows(listOf(bus, camera, maps), query = "a")
        assertEquals(emptySet<String>(), grouped.letters)
        assertEquals(listOf("OneBusAway", "Camera", "Maps"), grouped.ordered.map { it.item.shown })
    }

    @Test
    fun namesArePerProfile() {
        val list = name(listOf(maps, workMaps), mapOf(workMaps.key to "work maps"))
        assertEquals(listOf("Maps", "work maps"), list.map { it.shown })
    }

    @Test
    fun aBlankOrMissingNameMeansTheAppsOwn() {
        assertEquals("Maps", shownName(maps.key, "Maps", mapOf(maps.key to " ")))
        assertEquals("Maps", shownName(maps.key, "Maps", emptyMap()))
        assertEquals(listOf(camera, maps), name(listOf(maps, camera), emptyMap()))
    }

    private fun search(query: String, hidden: Set<String>) =
        appsFor(listOf(bus, camera, maps), query, hidden, App::key, App::shown)

    @Test
    fun hiddenAppsLeaveTheListAndSearch() {
        val hidden = setOf(maps.key)
        assertEquals(listOf(ShownApp(bus, false), ShownApp(camera, false)), search("", hidden))
        assertEquals(emptyList<ShownApp<App>>(), search("ma", hidden))
        assertEquals(listOf(ShownApp(camera, false)), search("cam", hidden))
    }

    @Test
    fun aHiddenAppsWholeNameStillFindsIt() {
        val hidden = setOf(maps.key)
        assertEquals(listOf(ShownApp(maps, true)), search("maps", hidden))
        assertEquals(listOf(ShownApp(maps, true)), search("  Maps ", hidden))
        assertEquals(emptyList<ShownApp<App>>(), search("map", hidden))
    }

    @Test
    fun hidingLeavesHistoryButNotPins() {
        val recents = listOf(maps.key, camera.key, bus.key)
        val pins = listOf(Pin.App(maps.key), Pin.Shortcut(maps.key, "home", "home"), Pin.App(camera.key))
        val shown = quickList(pins, recents, setOf(maps.key))
        // The hidden app and its shortcut keep their pins, in their places.
        assertEquals(pins, shown.pins)
        assertEquals(listOf(camera.key, bus.key), shown.history)
        assertEquals(QuickList(pins, recents), quickList(pins, recents, emptySet()))
    }

    @Test
    fun onlyPinsThatDrawARowAreCounted() {
        val gone = Pin.Action("hooks:old", "old")
        val pins = listOf(
            Pin.App(maps.key),
            Pin.App("com.example.removed/.Main#0"),
            Pin.Place("home"),
            Pin.Place("deleted"),
            gone,
            Pin.Action("hooks:lights", "lights"),
            Pin.Contact("lk", 7, "Sam"),
            // A shortcut its app no longer offers still draws, greyed, so it can be removed.
            Pin.Shortcut("com.example.removed/.Main#0", "home", "home"),
            // So does a place by a chosen way whose place was removed.
            Pin.PlaceWay("deleted", "transit", "com.example.maps", "old", "Maps"),
        )
        val drawn = drawnPins(pins, setOf(maps.key, camera.key), setOf("home", "work")) { it == gone }
        assertEquals(listOf(pins[0], pins[2], pins[5], pins[6], pins[7], pins[8]), drawn)
        assertEquals(emptyList<Pin>(), drawnPins(listOf(Pin.App(bus.key)), emptySet(), emptySet()) { false })
    }

    @Test
    fun theLauncherAndTheSettingsAppCannotBeHidden() {
        val launcher = "io.github.xerootg.gemstone"
        val home = "$launcher.MainActivity"
        val settings = setOf("com.android.settings")
        assertEquals("this launcher cannot be hidden", hideBlocked(launcher, home, launcher, settings))
        // The second copy that installs beside the everyday one is the launcher too.
        assertEquals("this launcher cannot be hidden", hideBlocked("$launcher.bench", home, launcher, settings))
        // The launcher's own apps can be hidden like any other.
        assertNull(hideBlocked(launcher, "$launcher.calculator.CalculatorActivity", launcher, settings))
        assertEquals(
            "the phone's settings stay within reach",
            hideBlocked("com.android.settings", "com.android.settings.Settings", launcher, settings),
        )
        assertNull(hideBlocked("com.example.maps", "com.example.maps.Main", launcher, settings))
        // Where two apps open the phone's settings, neither can be hidden.
        assertEquals(
            "the phone's settings stay within reach",
            hideBlocked("com.example.settings", "com.example.settings.Main", launcher, settings + "com.example.settings"),
        )
        assertNull(hideBlocked("io.github.xerootg.gemstoneish", "io.github.xerootg.gemstoneish.MainActivity", launcher, emptySet()))
    }

    @Test
    fun theLaunchersOwnAppsCannotBeUninstalledAlone() {
        val own = "io.github.xerootg.gemstone"
        assertEquals("part of this launcher", uninstallBlocked(own, true, own))
        // The other copy, and a copy in another profile, are other installs, and can go.
        assertNull(uninstallBlocked("$own.bench", true, own))
        assertNull(uninstallBlocked(own, false, own))
        assertNull(uninstallBlocked("com.example.maps", true, own))
    }

    @Test
    fun aPinnedShortcutThatHasGoneStaysGreyed() {
        assertEquals(ShortcutState.Ready, shortcutState(home = true, readable = true, offered = true, enabled = true))
        assertEquals(ShortcutState.Gone, shortcutState(home = true, readable = true, offered = false, enabled = false))
        assertEquals(ShortcutState.Gone, shortcutState(home = true, readable = true, offered = true, enabled = false))
        assertEquals(ShortcutState.NotHome, shortcutState(home = false, readable = true, offered = false, enabled = false))
        // A paused or locked profile says nothing about whether the shortcut is still there.
        assertEquals(ShortcutState.Unreadable, shortcutState(home = true, readable = false, offered = false, enabled = false))
        assertEquals("opens once its profile is unpaused and unlocked", shortcutBlockedLine(ShortcutState.Unreadable, "Maps"))
        assertNull(shortcutBlockedLine(ShortcutState.Ready, "Maps"))
        assertEquals("hold to remove: Maps no longer offers this", shortcutBlockedLine(ShortcutState.Gone, "Maps"))
        assertEquals("hold to remove: the app no longer offers this", shortcutBlockedLine(ShortcutState.Gone, null))
    }
}
