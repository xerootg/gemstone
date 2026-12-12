package io.github.xerootg.gemstone.navigation

import io.github.xerootg.gemstone.data.Pin
import io.github.xerootg.gemstone.sources.KeyValues
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlacesTest {
    private class MapValues : KeyValues {
        val map = HashMap<String, String>()
        override fun get(key: String) = map[key]
        override fun put(key: String, value: String?) {
            if (value == null) map.remove(key) else map[key] = value
        }
    }

    private fun store(values: KeyValues = MapValues()): PlaceStore {
        var next = 0
        return PlaceStore(values) { "id${next++}" }
    }

    private fun PlaceStore.names() = places.value.map { it.name }

    @Test
    fun addKeepsTheOrderAndTrimsWhatWasTyped() {
        val places = store()
        places.add(" home ", " 1 Main Street ")
        places.add("work", "47.6, -122.3")
        assertEquals(listOf(Place("id0", "home", "1 Main Street"), Place("id1", "work", "47.6, -122.3")), places.places.value)
    }

    @Test
    fun editKeepsTheIdAndThePlaceInTheList() {
        val places = store()
        places.add("home", "1 Main Street")
        places.add("work", "2 Side Road")
        places.edit("id0", "old home", "3 Hill Lane")
        assertEquals(listOf(Place("id0", "old home", "3 Hill Lane"), Place("id1", "work", "2 Side Road")), places.places.value)
    }

    @Test
    fun moveStepsAndStopsAtTheEnds() {
        val places = store()
        listOf("a", "b", "c").forEach { places.add(it, it) }
        places.move("id2", -1)
        assertEquals(listOf("a", "c", "b"), places.names())
        places.move("id0", -1)
        assertEquals(listOf("a", "c", "b"), places.names())
        places.move("id0", 1)
        assertEquals(listOf("c", "a", "b"), places.names())
        places.move("id1", 5)
        assertEquals(listOf("c", "a", "b"), places.names())
        places.move("missing", 1)
        assertEquals(listOf("c", "a", "b"), places.names())
    }

    @Test
    fun removeTakesOnlyThatPlace() {
        val places = store()
        listOf("a", "b", "c").forEach { places.add(it, it) }
        places.remove("id1")
        assertEquals(listOf("a", "c"), places.names())
    }

    @Test
    fun waysAddedToNavigationKeepTheirOrderAndGoWithTheirPlace() {
        val values = MapValues()
        val places = store(values)
        val work = places.add("work", "1 Main Street")
        val home = places.add("home", "2 Side Road")
        val transit = wayPin(work, Way(GOOGLE_MAPS, Mode.Transit), "Maps")
        val bus = wayPin(home, Way("org.onebusaway.android", Mode.Open), "OneBusAway")
        places.toggleQuickWay(transit)
        places.toggleQuickWay(bus)
        assertTrue(places.hasQuickWay(transit.copy(placeName = "office")))
        assertFalse(places.hasQuickWay(wayPin(work, Way(GOOGLE_MAPS, Mode.Walk), "Maps")))
        assertEquals(listOf(transit, bus), PlaceStore(values).quickWays.value)
        places.toggleQuickWay(transit)
        assertEquals(listOf(bus), places.quickWays.value)
        places.toggleQuickWay(transit)
        places.remove(home.id)
        assertEquals(listOf(transit), PlaceStore(values).quickWays.value)
        places.toggleQuickWay(transit)
        assertNull(values.get(PlaceStore.KEY_QUICK_WAYS))
    }

    @Test
    fun renamingAPlaceRenamesItsWaysOnNavigation() {
        val values = MapValues()
        val places = store(values)
        val work = places.add("work", "1 Main Street")
        val home = places.add("home", "2 Side Road")
        val transit = wayPin(work, Way(GOOGLE_MAPS, Mode.Transit), "Maps")
        val bus = wayPin(home, Way("org.onebusaway.android", Mode.Open), "OneBusAway")
        places.toggleQuickWay(transit)
        places.toggleQuickWay(bus)
        places.edit(work.id, " office ", "1 Main Street")
        assertEquals(listOf(transit.copy(placeName = "office"), bus), PlaceStore(values).quickWays.value)
    }

    @Test
    fun aQuickWayThatCannotBeReadIsLeftOut() {
        val values = MapValues()
        val transit = Pin.PlaceWay("a", Mode.Transit.key, GOOGLE_MAPS, "work", "Maps")
        values.put(PlaceStore.KEY_QUICK_WAYS, "placeway|broken\n${transit.encoded}\napp|com.example/.Main#0")
        assertEquals(listOf(transit), PlaceStore(values).quickWays.value)
    }

    @Test
    fun aQuickWayKeptTwiceReadsOnce() {
        // As a hand-edited or merged settings file may hold: the page keys its rows by the way.
        val values = MapValues()
        val transit = Pin.PlaceWay("a", Mode.Transit.key, GOOGLE_MAPS, "work", "Maps")
        val bus = Pin.PlaceWay("b", Mode.Open.key, "org.onebusaway.android", "home", "OneBusAway")
        values.put(PlaceStore.KEY_QUICK_WAYS, listOf(transit, bus, transit.copy(placeName = "office")).joinToString("\n") { it.encoded })
        val places = PlaceStore(values)
        assertEquals(listOf(transit, bus), places.quickWays.value)
        // Taking it off takes it off for good, with no second copy left behind.
        places.toggleQuickWay(transit)
        assertEquals(listOf(bus), PlaceStore(values).quickWays.value)
    }

    @Test
    fun aSecondStoreReadsTheSameList() {
        val values = MapValues()
        val first = store(values)
        first.add("home", "1 Main Street, Apt #4 & \"B\"")
        first.add("work", "47.6,-122.3")
        first.move("id1", -1)
        assertEquals(first.places.value, PlaceStore(values).places.value)
    }

    @Test
    fun aListWrittenByThisVersionReadsBack() {
        // Exactly as this version writes it, so a later change of shape must still read it.
        val values = MapValues()
        values.put(PlaceStore.KEY, """[{"id":"a","name":"home","address":"1 Main Street"},{"id":"b","name":"work","address":"47.6,-122.3"}]""")
        assertEquals(
            listOf(Place("a", "home", "1 Main Street"), Place("b", "work", "47.6,-122.3")),
            PlaceStore(values).places.value,
        )
    }

    @Test
    fun aDefaultWayKeepsAndReadsBack() {
        val values = MapValues()
        val first = store(values)
        first.add("home", "1 Main Street")
        first.add("work", "2 Side Road")
        val transit = Way(GOOGLE_MAPS, Mode.Transit)
        first.setWay("id1", transit)
        val again = PlaceStore(values)
        assertEquals(listOf(null, transit), again.places.value.map { it.way })
        assertEquals(transit, again.lastWay.value)
        // The new field is the only change to how a place is written.
        assertEquals(
            """[{"id":"id0","name":"home","address":"1 Main Street"},{"id":"id1","name":"work","address":"2 Side Road","way":"transit|com.google.android.apps.maps"}]""",
            values.get(PlaceStore.KEY),
        )
    }

    @Test
    fun aNewPlaceStartsWithTheLastDefault() {
        val places = store()
        places.add("home", "1 Main Street")
        assertNull(places.places.value.single().way)
        places.setWay("id0", Way("org.onebusaway.android", Mode.Open))
        val work = places.add("work", "2 Side Road")
        assertEquals(Way("org.onebusaway.android", Mode.Open), work.way)
    }

    @Test
    fun anOldListReadsWithNoDefaults() {
        val values = MapValues()
        values.put(PlaceStore.KEY, """[{"id":"a","name":"home","address":"1 Main Street"}]""")
        val store = PlaceStore(values)
        assertEquals(listOf(Place("a", "home", "1 Main Street")), store.places.value)
        assertNull(store.places.value.single().way)
        assertNull(store.lastWay.value)
        assertNull(store.apps.value)
    }

    @Test
    fun aWayFromALaterVersionReadsAsNoDefault() {
        val values = MapValues()
        values.put(PlaceStore.KEY, """[{"id":"a","name":"home","address":"1 Main Street","way":"cycle|com.google.android.apps.maps","later":1}]""")
        val store = PlaceStore(values)
        assertFalse(store.unreadable)
        assertEquals("home", store.places.value.single().name)
        assertNull(store.places.value.single().way)
    }

    @Test
    fun theFirstAppChoiceStartsFromTheStandIn() {
        val values = MapValues()
        val places = store(values)
        assertNull(places.apps.value)
        places.chooseApp("org.onebusaway.android", true, setOf(GOOGLE_MAPS))
        assertEquals(setOf(GOOGLE_MAPS, "org.onebusaway.android"), places.apps.value)
        places.chooseApp(GOOGLE_MAPS, false, setOf("ignored.now"))
        places.chooseApp("org.onebusaway.android", false, emptySet())
        // Chosen and empty is kept apart from never chosen.
        assertEquals(emptySet<String>(), PlaceStore(values).apps.value)
    }

    @Test
    fun anUnreadableListReadsAsNone() {
        val values = MapValues()
        values.put(PlaceStore.KEY, "not a list")
        val store = PlaceStore(values)
        assertEquals(emptyList<Place>(), store.places.value)
        // Flagged, so pins are not tidied away to match an empty list that was never written.
        assertTrue(store.unreadable)
        store.add("home", "1 Main Street")
        assertFalse(store.unreadable)
    }

    @Test
    fun aReadableListIsNotFlagged() {
        assertFalse(PlaceStore(MapValues()).unreadable)
    }
}
