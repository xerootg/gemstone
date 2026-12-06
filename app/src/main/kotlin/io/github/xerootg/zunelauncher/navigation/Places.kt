package io.github.xerootg.zunelauncher.navigation

import io.github.xerootg.zunelauncher.sources.KeyValues
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.util.UUID

/**
 * A place the owner keeps for directions: a name to show and the [address] exactly as typed, a
 * street address or a pair of coordinates, handed to the navigation app as it is. [id] never
 * changes, so a pin on home follows the place through edits. [wayKey] is the way a tap takes,
 * kept as [Way.key]; places saved before ways existed have none.
 */
@Serializable
data class Place(
    val id: String,
    val name: String,
    val address: String,
    @SerialName("way") val wayKey: String? = null,
) {
    /** The place's default way, or null when it has none or it is not one this version knows. */
    val way: Way? get() = wayKey?.let(Way::decode)
}

/**
 * The saved places, in the owner's order, with the apps the owner travels with and the last
 * default way chosen. They live in the launcher's own preferences on the phone, so they go along
 * with its other settings in the phone's backup, and nowhere else.
 */
class PlaceStore(private val values: KeyValues, private val newId: () -> String = { UUID.randomUUID().toString() }) {
    /** True while the stored list could not be read, so nothing should be tidied away to match it. */
    @Volatile
    var unreadable = false
        private set

    private val _places = MutableStateFlow(read())
    val places: StateFlow<List<Place>> = _places

    private val _apps = MutableStateFlow<Set<String>?>(values.get(KEY_APPS)?.split('\n')?.filterTo(HashSet()) { it.isNotEmpty() })

    /**
     * The packages the owner counts as navigation apps, or null until the owner first changes
     * the choice; until then the default maps app stands in for it.
     */
    val apps: StateFlow<Set<String>?> = _apps

    private val _lastWay = MutableStateFlow(values.get(KEY_LAST_WAY)?.let(Way::decode))

    /** The default way last chosen for any place, which a new place starts with. */
    val lastWay: StateFlow<Way?> = _lastWay

    /** Adds a place at the end of the list, with the last default way chosen, and returns it. */
    @Synchronized
    fun add(name: String, address: String): Place {
        val place = Place(newId(), name.trim(), address.trim(), _lastWay.value?.key)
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

    /** Makes [way] the default of the place [id], and the way places added from now on start with. */
    @Synchronized
    fun setWay(id: String, way: Way) {
        write(_places.value.map { if (it.id == id) it.copy(wayKey = way.key) else it })
        values.put(KEY_LAST_WAY, way.key)
        _lastWay.value = way
    }

    /**
     * Counts [pkg] as a navigation app when [on], or no longer when not. The first change starts
     * from [standIn], what stood in for the choice until then, and saves the whole choice.
     */
    @Synchronized
    fun chooseApp(pkg: String, on: Boolean, standIn: Set<String>) {
        val base = _apps.value ?: standIn
        val apps = if (on) base + pkg else base - pkg
        values.put(KEY_APPS, apps.sorted().joinToString("\n"))
        _apps.value = apps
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

        /** The navigation apps chosen, one package a line; absent until the owner first chooses. */
        const val KEY_APPS = "navigationApps"
        const val KEY_LAST_WAY = "lastWay"
        private val json = Json { ignoreUnknownKeys = true }
    }
}
