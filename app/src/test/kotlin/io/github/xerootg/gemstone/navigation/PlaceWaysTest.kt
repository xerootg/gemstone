package io.github.xerootg.gemstone.navigation

import io.github.xerootg.gemstone.contacts.AppPresence
import io.github.xerootg.gemstone.data.Pin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class PlaceWaysTest {
    private val bus = "org.onebusaway.android"
    private val osm = "net.osmand"
    private val work = Place("p1", "work", "1 Main St")
    private val home = Place("p2", "home", "47.6, -122.3")
    private val installed = setOf(GOOGLE_MAPS, WAZE, osm, bus)
    private val takesGeo = setOf(GOOGLE_MAPS, WAZE, osm)

    private fun state(pin: Pin.PlaceWay, places: List<Place> = listOf(work, home), unreadable: Boolean = false, known: Boolean = true, apps: Set<String> = installed, geo: Set<String> = takesGeo, presence: AppPresence? = AppPresence.Missing) =
        wayPinState(pin, places, unreadable, known, apps, geo, presence)

    /** What the pin opens: the way it takes, the app it is held to and the addresses tried in turn. */
    private fun opens(pin: Pin.PlaceWay): Pair<Way, List<String>> {
        val ready = state(pin) as WayPinState.Ready
        return ready.way to wayAddresses(ready.way, ready.place.name, destinationOf(ready.place.address))
    }

    @Test
    fun eachSupportedWayOpensStraightIntoItsAppAndMode() {
        val maps = "https://www.google.com/maps/dir/?api=1&destination=1%20Main%20St"
        val geo = "geo:0,0?q=1%20Main%20St"
        assertEquals(Way(GOOGLE_MAPS, Mode.Walk) to listOf("$maps&travelmode=walking&dir_action=navigate", geo), opens(wayPin(work, Way(GOOGLE_MAPS, Mode.Walk), "Maps")))
        assertEquals(Way(GOOGLE_MAPS, Mode.Transit) to listOf("$maps&travelmode=transit", geo), opens(wayPin(work, Way(GOOGLE_MAPS, Mode.Transit), "Maps")))
        assertEquals(Way(GOOGLE_MAPS, Mode.Drive) to listOf("$maps&travelmode=driving&dir_action=navigate", geo), opens(wayPin(work, Way(GOOGLE_MAPS, Mode.Drive), "Maps")))
        assertEquals(Way(WAZE, Mode.Drive) to listOf("https://waze.com/ul?q=1%20Main%20St&navigate=yes", geo), opens(wayPin(work, Way(WAZE, Mode.Drive), "Waze")))
        assertEquals(Way(osm, Mode.Show) to listOf("geo:47.6,-122.3?q=47.6,-122.3(home)"), opens(wayPin(home, Way(osm, Mode.Show), "OsmAnd")))
        // An app that cannot be handed a place has no address: it is opened as it is.
        assertEquals(Way(bus, Mode.Open) to emptyList<String>(), opens(wayPin(home, Way(bus, Mode.Open), "OneBusAway")))
    }

    @Test
    fun theWayTakenIsThePinsNotThePlacesDefault() {
        val walking = work.copy(wayKey = Way(GOOGLE_MAPS, Mode.Walk).key)
        val pin = wayPin(walking, Way(GOOGLE_MAPS, Mode.Transit), "Maps")
        assertEquals(WayPinState.Ready(walking, Way(GOOGLE_MAPS, Mode.Transit)), state(pin, listOf(walking)))
    }

    @Test
    fun aPinIsNamedForThePlaceAndTheModeOrTheApp() {
        assertEquals("work · transit", wayPinTitle("work", Mode.Transit.key, "Maps"))
        assertEquals("work · walk", wayPinTitle("work", Mode.Walk.key, "Maps"))
        assertEquals("work · drive", wayPinTitle("work", Mode.Drive.key, "Waze"))
        assertEquals("home · onebusaway", wayPinTitle("home", Mode.Open.key, "OneBusAway"))
        assertEquals("home · osmand", wayPinTitle("home", Mode.Show.key, "OsmAnd"))
    }

    @Test
    fun aScreenReaderHearsPlainWordsWithoutTheShownDot() {
        assertEquals("work, transit, transit with Maps", wayPinDescription("work", Mode.Transit.key, "Maps", "transit with Maps"))
        assertEquals("home, onebusaway", wayPinDescription("home", Mode.Open.key, "OneBusAway", null))
        assertFalse('·' in wayPinDescription("work", Mode.Walk.key, "Maps", "hold to remove: Maps is not installed"))
    }

    @Test
    fun theWayMenuSaysWhereEachWayIsKeptAlready() {
        assertEquals("transit with Maps", wayChoiceLabel("transit with Maps", pinned = false, added = false))
        assertEquals("transit with Maps · pinned", wayChoiceLabel("transit with Maps", pinned = true, added = false))
        assertEquals("transit with Maps · on navigation", wayChoiceLabel("transit with Maps", pinned = false, added = true))
        assertEquals("transit with Maps · pinned, on navigation", wayChoiceLabel("transit with Maps", pinned = true, added = true))
    }

    @Test
    fun eachPlaceAndWayIsItsOwnPin() {
        val transit = wayPin(work, Way(GOOGLE_MAPS, Mode.Transit), "Maps")
        val walk = wayPin(work, Way(GOOGLE_MAPS, Mode.Walk), "Maps")
        val wazeDrive = wayPin(work, Way(WAZE, Mode.Drive), "Waze")
        val mapsDrive = wayPin(work, Way(GOOGLE_MAPS, Mode.Drive), "Maps")
        val homeTransit = wayPin(home, Way(GOOGLE_MAPS, Mode.Transit), "Maps")
        val all = listOf(transit, walk, wazeDrive, mapsDrive, homeTransit, Pin.Place(work.id))
        assertEquals(all.size, all.map { it.identity }.toSet().size)
        // A place renamed, or an app named differently, is still the same pin.
        assertEquals(transit.identity, wayPin(work.copy(name = "office"), Way(GOOGLE_MAPS, Mode.Transit), "Google Maps").identity)
    }

    @Test
    fun aRemovedPlaceOrAGoneAppGreysThePinSayingWhy() {
        val transit = wayPin(work, Way(GOOGLE_MAPS, Mode.Transit), "Maps")
        assertSame(WayPinState.PlaceGone, state(transit, places = listOf(home)))
        assertEquals("hold to remove: work is no longer a saved place", wayPinLine(WayPinState.PlaceGone, transit))
        assertSame(WayPinState.AppGone, state(transit, apps = setOf(WAZE)))
        assertEquals("hold to remove: Maps is not installed", wayPinLine(WayPinState.AppGone, transit))
        // The place is the reason given when both are gone: there is nowhere to go either way.
        assertSame(WayPinState.PlaceGone, state(transit, places = emptyList(), apps = emptySet()))
        assertNull(wayPinLine(state(transit), transit))
    }

    @Test
    fun nothingIsCalledGoneBeforeItIsKnown() {
        val transit = wayPin(work, Way(GOOGLE_MAPS, Mode.Transit), "Maps")
        // Places that could not be read say nothing about this one.
        assertSame(WayPinState.Unreadable, state(transit, places = emptyList(), unreadable = true))
        assertEquals("the saved places could not be read on this phone", wayPinLine(WayPinState.Unreadable, transit))
        // Until the apps list has arrived the app is taken as there.
        assertEquals(WayPinState.Ready(work, Way(GOOGLE_MAPS, Mode.Transit)), state(transit, known = false, apps = emptySet()))
    }

    @Test
    fun anAppNotYetAskedAboutSaysItIsBeingChecked() {
        val transit = wayPin(work, Way(GOOGLE_MAPS, Mode.Transit), "Maps")
        // Missing from the list, and the phone has not yet said why: not gone, but not ready
        // either, as there is no entry a tap could open.
        assertSame(WayPinState.Checking, state(transit, apps = emptySet(), presence = null))
        assertEquals("checking whether Maps is on this phone; tap to check again", wayPinLine(WayPinState.Checking, transit))
        // An app in the list needs no asking.
        assertEquals(WayPinState.Ready(work, Way(GOOGLE_MAPS, Mode.Transit)), state(transit, presence = null))
        // The place is still asked about first.
        assertSame(WayPinState.PlaceGone, state(transit, places = listOf(home), apps = emptySet(), presence = null))
    }

    @Test
    fun anAppInstalledButNotInTheAppsListIsNotCalledUninstalled() {
        val transit = wayPin(work, Way(GOOGLE_MAPS, Mode.Transit), "Maps")
        assertSame(WayPinState.AppUnlisted, state(transit, apps = setOf(WAZE), presence = AppPresence.Ready))
        val line = wayPinLine(WayPinState.AppUnlisted, transit)
        assertEquals("hold to remove: Maps is installed but not in the apps list", line)
        assertNotEquals(wayPinLine(WayPinState.AppGone, transit), line)
    }

    @Test
    fun anAppTurnedOffIsNotCalledGone() {
        val transit = wayPin(work, Way(GOOGLE_MAPS, Mode.Transit), "Maps")
        assertSame(WayPinState.AppOff, state(transit, apps = setOf(WAZE), presence = AppPresence.Off))
        assertEquals("opens once Maps is turned on again", wayPinLine(WayPinState.AppOff, transit))
        // The place is still asked about first.
        assertSame(WayPinState.PlaceGone, state(transit, places = listOf(home), apps = setOf(WAZE), presence = AppPresence.Off))
        // An app in the list is used whatever was last said about it.
        assertEquals(WayPinState.Ready(work, Way(GOOGLE_MAPS, Mode.Transit)), state(transit, presence = AppPresence.Off))
    }

    @Test
    fun aWayTheAppNoLongerOffersIsGone() {
        val cycle = Pin.PlaceWay(work.id, "cycle", GOOGLE_MAPS, "work", "Maps")
        assertSame(WayPinState.WayGone, state(cycle))
        assertEquals("hold to remove: Maps cannot be asked for this", wayPinLine(WayPinState.WayGone, cycle))
        assertSame(WayPinState.WayGone, state(Pin.PlaceWay(work.id, Mode.Walk.key, WAZE, "work", "Waze")))
    }

    @Test
    fun anAppThatChangedBetweenShowingAndOpeningTakesItsOneWay() {
        assertEquals(Way(bus, Mode.Show), pinnedWay(bus, Mode.Open, takesGeo = true))
        assertEquals(Way(osm, Mode.Open), pinnedWay(osm, Mode.Show, takesGeo = false))
        assertNull(pinnedWay(GOOGLE_MAPS, Mode.Show, takesGeo = true))
        assertEquals(Way(GOOGLE_MAPS, Mode.Transit), pinnedWay(GOOGLE_MAPS, Mode.Transit, takesGeo = false))
    }

    @Test
    fun renamingAPlaceRenamesOnlyItsWayPins() {
        val transit = wayPin(work, Way(GOOGLE_MAPS, Mode.Transit), "Maps")
        assertEquals(transit.copy(placeName = "office"), renamedPin(transit, work.id, "office"))
        assertSame(transit, renamedPin(transit, home.id, "office"))
        assertEquals(Pin.Place(work.id), renamedPin(Pin.Place(work.id), work.id, "office"))
    }

    @Test
    fun thePlacePageSaysWhereEachWayIsKept() {
        assertEquals("pinned to home and on navigation", wayKeptLine(pinned = true, added = true))
        assertEquals("pinned to home", wayKeptLine(pinned = true, added = false))
        assertEquals("on navigation", wayKeptLine(pinned = false, added = true))
        assertNotEquals("", wayKeptLine(pinned = false, added = false))
    }
}
