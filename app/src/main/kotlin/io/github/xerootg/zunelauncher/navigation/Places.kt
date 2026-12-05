package io.github.xerootg.zunelauncher.navigation

import io.github.xerootg.zunelauncher.sources.KeyValues
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.util.UUID

/**
 * A place the owner keeps for directions: a name to show and the [address] exactly as typed, a
 * street address or a pair of coordinates, handed to the maps app as it is. [id] never changes,
 * so a pin on home follows the place through edits.
 */
@Serializable
data class Place(val id: String, val name: String, val address: String)

/**
 * The saved places, in the owner's order. They live in the launcher's own preferences on the
 * phone, so they go along with its other settings in the phone's backup, and nowhere else.
 */
class PlaceStore(private val values: KeyValues, private val newId: () -> String = { UUID.randomUUID().toString() }) {
    /** True while the stored list could not be read, so nothing should be tidied away to match it. */
    @Volatile
    var unreadable = false
        private set

    private val _places = MutableStateFlow(read())
    val places: StateFlow<List<Place>> = _places

    /** Adds a place at the end of the list and returns it. */
    @Synchronized
    fun add(name: String, address: String): Place {
        val place = Place(newId(), name.trim(), address.trim())
        write(_places.value + place)
        return place
    }

    /** Changes the name and address of the place [id], keeping its place in the list. */
    @Synchronized
    fun edit(id: String, name: String, address: String) {
        write(_places.value.map { if (it.id == id) it.copy(name = name.trim(), address = address.trim()) else it })
    }

    /** Moves the place [id] [by] steps, up when negative; it stops at either end of the list. */
    @Synchronized
    fun move(id: String, by: Int) {
        val list = _places.value.toMutableList()
        val from = list.indexOfFirst { it.id == id }
        if (from < 0) return
        val to = (from + by).coerceIn(0, list.lastIndex)
        if (to == from) return
        list.add(to, list.removeAt(from))
        write(list)
    }

    @Synchronized
    fun remove(id: String) {
        write(_places.value.filter { it.id != id })
    }

    // A list that cannot be read, as one written by some future version in another shape, reads
    // as none rather than failing the launcher. Nothing is written over it until a change, but
    // the first add or edit after that replaces it for good.
    private fun read(): List<Place> = values.get(KEY)?.let {
        try {
            json.decodeFromString(ListSerializer(Place.serializer()), it)
        } catch (e: Exception) {
            unreadable = true
            emptyList()
        }
    }.orEmpty()

    private fun write(places: List<Place>) {
        values.put(KEY, json.encodeToString(ListSerializer(Place.serializer()), places))
        unreadable = false
        _places.value = places
    }

    companion object {
        /** The preference the list is kept under. */
        const val KEY = "places"
        private val json = Json { ignoreUnknownKeys = true }
    }
}
