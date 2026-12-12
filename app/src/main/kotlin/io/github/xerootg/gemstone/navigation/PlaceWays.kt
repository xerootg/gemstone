package io.github.xerootg.gemstone.navigation

import io.github.xerootg.gemstone.contacts.AppPresence
import io.github.xerootg.gemstone.data.Pin

/**
 * A place taken one chosen way, as a home pin or a row on the navigation page: [place] by [way],
 * with the app under the name the launcher shows for it ([appName]) kept to name it once gone.
 */
fun wayPin(place: Place, way: Way, appName: String) = Pin.PlaceWay(place.id, way.mode.key, way.pkg, place.name, appName)

/** The modes a place's name is enough to tell apart; any other way is named for its app instead. */
private val Travels = setOf(Mode.Walk.key, Mode.Transit.key, Mode.Drive.key)

/**
 * What tells apart ways of one place, for the mode kept as [mode] with [app]: the travel mode
 * where there is one, otherwise the app, as "show" or "open" alone would not say where.
 */
fun wayPinWay(mode: String, app: String): String = if (mode in Travels) mode else app.lowercase()

/** The name of [place] taken by the mode kept as [mode] with [app], as shown: "work · transit". */
fun wayPinTitle(place: String, mode: String, app: String): String = "$place · ${wayPinWay(mode, app)}"

/**
 * What a screen reader hears for [place] taken by [mode] with [app], with the [line] under it:
 * plain words apart by commas, so no symbol of the shown name is read out.
 */
fun wayPinDescription(place: String, mode: String, app: String, line: String?): String =
    listOfNotNull(place, wayPinWay(mode, app), line).joinToString(", ")

/**
 * The way the app [pkg] takes [mode] now, given whether it takes a map address ([takesGeo]); null
 * when the app no longer offers it. An app that offers a single way, which has since changed
 * between showing and opening, takes that way, as a place's default does.
 */
fun pinnedWay(pkg: String, mode: Mode, takesGeo: Boolean): Way? {
    val modes = modesFor(pkg, takesGeo)
    if (mode in modes) return Way(pkg, mode)
    val single = modes.singleOrNull()
    val swapped = mode == Mode.Show || mode == Mode.Open
    return if (swapped && (single == Mode.Show || single == Mode.Open)) Way(pkg, single) else null
}

/** Where a place taken a chosen way stands now. */
sealed interface WayPinState {
    data class Ready(val place: Place, val way: Way) : WayPinState

    /** The saved places could not be read just now, which says nothing about whether the place is still there. */
    data object Unreadable : WayPinState
    data object PlaceGone : WayPinState
    data object AppGone : WayPinState

    /**
     * The app is missing from the apps list and the phone has not yet said why: it may be gone,
     * turned off or only unlisted. Shown as such, since a tap could not yet go anywhere.
     */
    data object Checking : WayPinState

    /** The app is on the phone but turned off, so the pin works again once it is turned back on. */
    data object AppOff : WayPinState

    /** The app is on the phone and on, but has no entry in the apps list for the launcher to open it by. */
    data object AppUnlisted : WayPinState

    /** The app is there but cannot be asked for this, as with a mode a later version kept. */
    data object WayGone : WayPinState
}

/**
 * What [pin] finds among the saved [places] (which may be [unreadable]) and the [installed]
 * packages of the owner's own profile, which of them take a map address being [takesGeo]. An
 * app missing from [installed] may still be on the phone, turned off or with no entry in the
 * apps list, which [presence] says once the phone has been asked (null until then). The place is
 * asked about first: without it there is nowhere to go, whatever the app. Until the apps are
 * [known] the app is taken as there, so nothing is greyed before the list has arrived.
 */
fun wayPinState(
    pin: Pin.PlaceWay,
    places: List<Place>,
    unreadable: Boolean,
    known: Boolean,
    installed: Set<String>,
    takesGeo: Set<String>,
    presence: AppPresence?,
): WayPinState {
    val place = places.firstOrNull { it.id == pin.id } ?: return if (unreadable) WayPinState.Unreadable else WayPinState.PlaceGone
    val mode = Mode.entries.firstOrNull { it.key == pin.mode } ?: return WayPinState.WayGone
    if (!known) return WayPinState.Ready(place, Way(pin.pkg, mode))
    if (pin.pkg !in installed) {
        return when (presence) {
            null -> WayPinState.Checking
            AppPresence.Off -> WayPinState.AppOff
            AppPresence.Missing -> WayPinState.AppGone
            AppPresence.Ready -> WayPinState.AppUnlisted
        }
    }
    return pinnedWay(pin.pkg, mode, pin.pkg in takesGeo)?.let { WayPinState.Ready(place, it) } ?: WayPinState.WayGone
}

/** The line under a place taken a chosen way that cannot be, saying why; null when it can. */
fun wayPinLine(state: WayPinState, pin: Pin.PlaceWay): String? = when (state) {
    is WayPinState.Ready -> null
    WayPinState.Unreadable -> "the saved places could not be read on this phone"
    WayPinState.PlaceGone -> "hold to remove: ${pin.placeName} is no longer a saved place"
    WayPinState.AppGone -> "hold to remove: ${pin.appName} is not installed"
    WayPinState.Checking -> "checking whether ${pin.appName} is on this phone; tap to check again"
    WayPinState.AppOff -> "opens once ${pin.appName} is turned on again"
    WayPinState.AppUnlisted -> "hold to remove: ${pin.appName} is installed but not in the apps list"
    WayPinState.WayGone -> "hold to remove: ${pin.appName} cannot be asked for this"
}

/**
 * [pin] with the place [id]'s name now [name], so a pin whose place is later removed is named as
 * the owner last knew it. Any other pin is returned as it is.
 */
fun renamedPin(pin: Pin, id: String, name: String): Pin =
    if (pin is Pin.PlaceWay && pin.id == id && pin.placeName != name) pin.copy(placeName = name) else pin

/**
 * A way of a place as an entry of its "pin or add a way" menu: the way's [label], and where it is
 * kept already, so that shows before its own menu is opened.
 */
fun wayChoiceLabel(label: String, pinned: Boolean, added: Boolean): String = when {
    pinned && added -> "$label · pinned, on navigation"
    pinned -> "$label · pinned"
    added -> "$label · on navigation"
    else -> label
}

/** Where a place by one way is kept, [pinned] to home or [added] to navigation, as its line on the place's page. */
fun wayKeptLine(pinned: Boolean, added: Boolean): String = when {
    pinned && added -> "pinned to home and on navigation"
    pinned -> "pinned to home"
    added -> "on navigation"
    else -> "tap to pin to home or add to navigation"
}
