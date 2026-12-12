package io.github.xerootg.gemstone.navigation

/**
 * What a navigation app is asked to do with a place. [key] is how it is kept, so it never
 * changes once released, whatever the entry is named.
 */
enum class Mode(val key: String) {
    /** Walking directions, guidance started at once. */
    Walk("walk"),

    /** A transit plan to the place. */
    Transit("transit"),

    /** Driving directions, guidance started at once. */
    Drive("drive"),

    /** The place shown in the app, for an app that takes a map address but no travel mode. */
    Show("show"),

    /** The app itself, for an app that cannot be handed a destination. */
    Open("open"),
}

/** One way to reach a place: an app of the owner's own profile, by package, and what it is asked to do. */
data class Way(val pkg: String, val mode: Mode) {
    /** How the way is kept beside a place: the mode, then the package, which never holds '|'. */
    val key: String get() = "${mode.key}|$pkg"

    companion object {
        /**
         * The way kept as [key], or null when it is not one: as one written by a later version
         * with a mode this one does not know, which then reads as no default rather than failing.
         */
        fun decode(key: String): Way? {
            val mode = Mode.entries.firstOrNull { it.key == key.substringBefore('|') } ?: return null
            val pkg = key.substringAfter('|', "")
            return if (pkg.isEmpty()) null else Way(pkg, mode)
        }
    }
}

/**
 * What the app [pkg] can be asked to do. Google Maps takes a travel mode, so it offers walking,
 * transit and driving; Waze drives; any other app that takes a map address ([takesGeo]) shows the
 * place; an app that takes none can only be opened.
 */
fun modesFor(pkg: String, takesGeo: Boolean): List<Mode> = when {
    pkg == GOOGLE_MAPS -> listOf(Mode.Walk, Mode.Transit, Mode.Drive)
    pkg == WAZE -> listOf(Mode.Drive)
    takesGeo -> listOf(Mode.Show)
    else -> listOf(Mode.Open)
}

/** A way as a menu entry, with the app under the name the launcher shows for it. */
fun wayLabel(mode: Mode, app: String): String = when (mode) {
    Mode.Walk -> "walk with $app"
    Mode.Transit -> "transit with $app"
    Mode.Drive -> "drive with $app"
    Mode.Show -> "show in $app"
    Mode.Open -> "open $app"
}

/**
 * The addresses to hand [way]'s app for the place [name] at [destination], in the order to try:
 * the app's own link for the mode first, then the generic map address any maps app takes. When
 * every one fails, or there is none, the app itself is opened.
 */
fun wayAddresses(way: Way, name: String, destination: Destination): List<String> {
    val generic = geoAddress(name, destination)
    return when (way.mode) {
        Mode.Walk -> listOf(mapsDirections(destination, Travel.Walking), generic)
        Mode.Transit -> listOf(mapsDirections(destination, Travel.Transit), generic)
        Mode.Drive -> listOf(if (way.pkg == WAZE) wazeGuidance(destination) else mapsDirections(destination, Travel.Driving), generic)
        Mode.Show -> listOf(generic)
        Mode.Open -> emptyList()
    }
}

/**
 * The way a tap on a place takes among the [offered] ways, which start with the default maps
 * app's. The place's [own] default comes first. One kept for an app that offers a single way
 * which has since changed between showing and opening (an added app that now takes a map
 * address, say) takes that app's way. A default whose app is no longer chosen or installed is
 * passed over, so it comes back if the app does. A place with no default of its own goes as
 * places always went: the first app's driving way if it drives, else its only way.
 */
fun defaultWay(own: Way?, offered: List<Way>): Way? {
    own?.takeIf { it in offered }?.let { return it }
    if (own != null && (own.mode == Mode.Open || own.mode == Mode.Show)) {
        offered.filter { it.pkg == own.pkg }.singleOrNull()?.let { return it }
    }
    val first = offered.firstOrNull() ?: return null
    return offered.firstOrNull { it.pkg == first.pkg && it.mode == Mode.Drive } ?: first
}

/**
 * The entries of a place's "default" menu: every [offered] way, each with why it cannot be
 * chosen, or null. Only the place's [own] stored default is greyed. A way a tap merely falls
 * back to is not kept anywhere and can move to another app when the system default changes, so
 * it stays choosable, to be kept for good.
 */
fun defaultChoices(own: Way?, offered: List<Way>): List<Pair<Way, String?>> =
    offered.map { it to if (it == own) "already the default" else null }

/**
 * The chosen apps among [installed] (one entry a package): the [saved] choice, or until there is
 * one the [standIn] default maps app. The default maps app comes first, then the rest by name.
 * A chosen app that is no longer installed is left out, and comes back if it is reinstalled.
 */
fun <T> chosenApps(installed: List<T>, saved: Set<String>?, standIn: Set<String>, pkg: (T) -> String, label: (T) -> String): List<T> {
    val pkgs = saved ?: standIn
    return installed.filter { pkg(it) in pkgs }.sortedWith(compareBy({ pkg(it) !in standIn }, { label(it).lowercase() }))
}

/**
 * The choice of apps after [pkg] is switched [on] or off. The first change starts from the
 * [standIn], so the default maps app stays on unless that change is to switch it off.
 */
fun choiceAfter(saved: Set<String>?, standIn: Set<String>, pkg: String, on: Boolean): Set<String> {
    val base = saved ?: standIn
    return if (on) base + pkg else base - pkg
}

/** Said where a place cannot be reached because the owner's chosen navigation apps are all gone. */
const val NO_APP_CHOSEN = "no navigation app chosen: choose one in settings, under navigation apps"

/** What a tap on a place does. */
sealed interface PlaceTap {
    data class Go(val way: Way) : PlaceTap

    /** No navigation app chosen yet and several maps apps with no default: the system asks. */
    data object Chooser : PlaceTap

    /** Nothing can take the place; [reason] says why. */
    data class Blocked(val reason: String) : PlaceTap
}

/**
 * The tap on a place with default [own], given the [offered] ways.
 * Until the owner has [saved] a choice of apps, several maps apps with no default ([chooser]) go
 * to the system's chooser, as "open maps" does.
 */
fun placeTap(own: Way?, offered: List<Way>, saved: Boolean, chooser: Boolean): PlaceTap {
    val way = defaultWay(own, offered)
    return when {
        way != null -> PlaceTap.Go(way)
        saved -> PlaceTap.Blocked(NO_APP_CHOSEN)
        chooser -> PlaceTap.Chooser
        else -> PlaceTap.Blocked(NO_MAPS)
    }
}

/**
 * The navigation apps' line: the apps chosen, or until the owner chooses, the default maps app
 * that stands in for the choice.
 */
fun navigationAppsLine(saved: Boolean, chosen: List<String>): String = when {
    chosen.isEmpty() && saved -> "none chosen; tap to choose"
    chosen.isEmpty() -> "tap to choose the apps you travel with"
    saved -> chosen.joinToString(", ")
    else -> "${chosen.joinToString(", ")}, your default maps app; tap to choose more"
}
