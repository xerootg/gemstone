package io.github.xerootg.gemstone.navigation

import io.github.xerootg.gemstone.data.Pin
import io.github.xerootg.gemstone.sources.KeyValues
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
 * The saved places, in the owner's order, with the apps the owner travels with, the last
 * default way chosen and the places by chosen ways added to the navigation page. They live in
 * the launcher's own preferences on the phone, so they go along with its other settings in the
 * phone's backup, and nowhere else.
 */
class PlaceStore(private val values: KeyValues, private val newId: () -> String = { UUID.randomUUID().toString() }) {
    /**
     * True while the stored list could not be read, so nothing should be tidied away to match it.
     * Not observable itself: it only changes as [places] is read or written, so whatever watches
     * [places] reads it afresh at the same moment.
     */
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

    // A way kept twice, as a hand-edited or merged settings file can hold, reads once, at its
    // first place: the page keys its rows by the way, and a repeated key would fail the list.
    private val _quickWays = MutableStateFlow(
        values.get(KEY_QUICK_WAYS)?.split('\n')?.mapNotNull { Pin.decode(it) as? Pin.PlaceWay }.orEmpty().distinctBy { it.identity },
    )

    /** The places by chosen ways the navigation page lists above the places, in the order added. */
    val quickWays: StateFlow<List<Pin.PlaceWay>> = _quickWays

    fun hasQuickWay(pin: Pin.PlaceWay) = _quickWays.value.any { it.identity == pin.identity }

    /** Adds [pin] to the navigation page at the end, or takes it off when it is already there. */
    @Synchronized
    fun toggleQuickWay(pin: Pin.PlaceWay) {
        val now = _quickWays.value
        writeQuickWays(if (hasQuickWay(pin)) now.filter { it.identity != pin.identity } else now + pin)
    }

    /** Adds a place at the end of the list, with the last default way chosen, and returns it. */
    @Synchronized
    fun add(name: String, address: String): Place {
        val place = Place(newId(), name.trim(), address.trim(), _lastWay.value?.key)
        write(_places.value + place)
        return place
    }

    /**
     * Changes the name and address of the place [id], keeping its place in the list, and the name
     * its ways on the navigation page keep, so one pinned from there carries the new name. The
     * screens change a place through [editPlace], which renames its home pins as well.
     */
    @Synchronized
    fun edit(id: String, name: String, address: String) {
        write(_places.value.map { if (it.id == id) it.copy(name = name.trim(), address = address.trim()) else it })
        writeQuickWays(_quickWays.value.map { renamedPin(it, id, name.trim()) as Pin.PlaceWay })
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

    /** Removes the place [id], and its ways from the navigation page, which stand on the same page. */
    @Synchronized
    fun remove(id: String) {
        write(_places.value.filter { it.id != id })
        writeQuickWays(_quickWays.value.filter { it.id != id })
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
        val apps = choiceAfter(_apps.value, standIn, pkg, on)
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

    private fun writeQuickWays(pins: List<Pin.PlaceWay>) {
        if (pins == _quickWays.value) return
        values.put(KEY_QUICK_WAYS, pins.joinToString("\n") { it.encoded }.takeIf { pins.isNotEmpty() })
        _quickWays.value = pins
    }

    companion object {
        /** The preference the list is kept under. */
        const val KEY = "places"

        /** The navigation apps chosen, one package a line; absent until the owner first chooses. */
        const val KEY_APPS = "navigationApps"
        const val KEY_LAST_WAY = "lastWay"

        /** The places by chosen ways on the navigation page, one encoded pin a line; absent while there are none. */
        const val KEY_QUICK_WAYS = "quickWays"
        private val json = Json { ignoreUnknownKeys = true }
    }
}
