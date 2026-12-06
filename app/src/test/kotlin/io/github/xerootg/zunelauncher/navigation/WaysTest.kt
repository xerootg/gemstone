package io.github.xerootg.zunelauncher.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WaysTest {
    private val bus = "org.onebusaway.android"
    private val osm = "net.osmand"

    @Test
    fun eachKindOfAppOffersItsWays() {
        assertEquals(listOf(Mode.Walk, Mode.Transit, Mode.Drive), modesFor(GOOGLE_MAPS, takesGeo = true))
        assertEquals(listOf(Mode.Drive), modesFor(WAZE, takesGeo = true))
        assertEquals(listOf(Mode.Show), modesFor(osm, takesGeo = true))
        assertEquals(listOf(Mode.Open), modesFor(bus, takesGeo = false))
    }

    @Test
    fun waysReadAsMenuEntries() {
        assertEquals("walk with Google Maps", wayLabel(Mode.Walk, "Google Maps"))
        assertEquals("transit with Google Maps", wayLabel(Mode.Transit, "Google Maps"))
        assertEquals("drive with Waze", wayLabel(Mode.Drive, "Waze"))
        assertEquals("show in OsmAnd", wayLabel(Mode.Show, "OsmAnd"))
        assertEquals("open OneBusAway", wayLabel(Mode.Open, "OneBusAway"))
    }

    @Test
    fun theOwnLinkComesFirstThenTheGenericAddress() {
        val street = destinationOf("1 Main St")
        val geo = "geo:0,0?q=1%20Main%20St"
        val maps = "https://www.google.com/maps/dir/?api=1&destination=1%20Main%20St"
        assertEquals(listOf("$maps&travelmode=walking&dir_action=navigate", geo), wayAddresses(Way(GOOGLE_MAPS, Mode.Walk), "home", street))
        assertEquals(listOf("$maps&travelmode=transit", geo), wayAddresses(Way(GOOGLE_MAPS, Mode.Transit), "home", street))
        assertEquals(listOf("$maps&travelmode=driving&dir_action=navigate", geo), wayAddresses(Way(GOOGLE_MAPS, Mode.Drive), "home", street))
        assertEquals(listOf("https://waze.com/ul?q=1%20Main%20St&navigate=yes", geo), wayAddresses(Way(WAZE, Mode.Drive), "home", street))
    }

    @Test
    fun showingTakesOnlyTheGenericAddressAndOpeningTakesNone() {
        val point = destinationOf("47.6, -122.3")
        assertEquals(listOf("geo:47.6,-122.3?q=47.6,-122.3(work)"), wayAddresses(Way(osm, Mode.Show), "work", point))
        assertEquals(emptyList<String>(), wayAddresses(Way(bus, Mode.Open), "work", point))
    }

    @Test
    fun aWayKeepsAndReadsBack() {
        for (mode in Mode.entries) assertEquals(Way(GOOGLE_MAPS, mode), Way.decode(Way(GOOGLE_MAPS, mode).key))
        assertEquals("transit|com.google.android.apps.maps", Way(GOOGLE_MAPS, Mode.Transit).key)
    }

    @Test
    fun anUnknownWayReadsAsNone() {
        assertNull(Way.decode("cycle|com.google.android.apps.maps"))
        assertNull(Way.decode("walk|"))
        assertNull(Way.decode("walk"))
        assertNull(Way.decode(""))
    }

    private val walk = Way(GOOGLE_MAPS, Mode.Walk)
    private val transit = Way(GOOGLE_MAPS, Mode.Transit)
    private val open = Way(bus, Mode.Open)
    private val offered = listOf(walk, transit, Way(GOOGLE_MAPS, Mode.Drive), open)

    @Test
    fun theDefaultIsThePlacesOwnThenTheLastThenTheFirst() {
        assertEquals(open, defaultWay(open, offered, transit))
        assertEquals(transit, defaultWay(null, offered, transit))
        assertEquals(walk, defaultWay(null, offered, null))
        // A default whose app is no longer chosen is passed over.
        assertEquals(transit, defaultWay(Way(WAZE, Mode.Drive), offered, transit))
        assertEquals(walk, defaultWay(Way(WAZE, Mode.Drive), offered, Way(osm, Mode.Show)))
        assertNull(defaultWay(open, emptyList(), transit))
    }

    @Test
    fun aTapGoesTheDefaultWayOrSaysWhyNot() {
        assertEquals(PlaceTap.Go(open), placeTap(open, offered, null, saved = true, chooser = false))
        assertEquals(PlaceTap.Go(walk), placeTap(null, offered, null, saved = false, chooser = true))
        // Before any choice, several maps apps and no default ask the system.
        assertEquals(PlaceTap.Chooser, placeTap(null, emptyList(), null, saved = false, chooser = true))
        assertEquals(PlaceTap.Blocked(NO_MAPS), placeTap(null, emptyList(), null, saved = false, chooser = false))
        // Once chosen, the choice holds even with nothing of it installed.
        assertEquals(PlaceTap.Blocked(NO_APP_CHOSEN), placeTap(walk, emptyList(), walk, saved = true, chooser = true))
    }

    @Test
    fun theAppsLineSaysWhatIsChosen() {
        assertEquals("Maps, OneBusAway", navigationAppsLine(saved = true, chosen = listOf("Maps", "OneBusAway")))
        assertEquals("none chosen; tap to choose", navigationAppsLine(saved = true, chosen = emptyList()))
        assertEquals("Maps, your default maps app; tap to choose more", navigationAppsLine(saved = false, chosen = listOf("Maps")))
        assertEquals("tap to choose the apps you travel with", navigationAppsLine(saved = false, chosen = emptyList()))
    }
}
