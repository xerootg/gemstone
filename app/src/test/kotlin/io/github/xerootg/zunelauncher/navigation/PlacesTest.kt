package io.github.xerootg.zunelauncher.navigation

import io.github.xerootg.zunelauncher.sources.KeyValues
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
