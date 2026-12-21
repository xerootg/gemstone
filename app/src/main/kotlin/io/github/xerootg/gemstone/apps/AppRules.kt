package io.github.xerootg.gemstone.apps

import io.github.xerootg.gemstone.data.Pin
import io.github.xerootg.gemstone.ui.LetterRow
import io.github.xerootg.gemstone.ui.Lettered
import io.github.xerootg.gemstone.ui.lettered

/**
 * The name the launcher shows for the app [key]: the owner's own name for it where there is
 * one, otherwise the app's [own] label.
 */
fun shownName(key: String, own: String, names: Map<String, String>): String = names[key]?.takeIf { it.isNotBlank() } ?: own

/**
 * [items] under the names the launcher shows ([relabel] copies an item under its shown name),
 * in that name's order, so each app sorts and files under the letter of its new name.
 */
fun <T> named(items: List<T>, names: Map<String, String>, key: (T) -> String, own: (T) -> String, relabel: (T, String) -> T): List<T> =
    items.map { item -> item to shownName(key(item), own(item), names) }
        .sortedBy { (_, name) -> name.lowercase() }
        .map { (item, name) -> if (name == own(item)) item else relabel(item, name) }

/** One app the apps list shows, and whether it is a hidden app found only by its exact name. */
data class ShownApp<T>(val item: T, val hidden: Boolean)

/**
 * What the apps list shows for [query] among [items] (in list order), each named by [name].
 * With no query, every app that is not [hidden]. With one, those whose name holds it; a hidden
 * app shows too when the query is its whole name, so the owner can always reach it again.
 */
fun <T> appsFor(items: List<T>, query: String, hidden: Set<String>, key: (T) -> String, name: (T) -> String): List<ShownApp<T>> {
    val wanted = query.trim()
    return items.mapNotNull { item ->
        val isHidden = key(item) in hidden
        when {
            wanted.isEmpty() -> if (isHidden) null else ShownApp(item, false)
            isHidden -> if (name(item).equals(wanted, ignoreCase = true)) ShownApp(item, true) else null
            name(item).contains(wanted, ignoreCase = true) -> ShownApp(item, false)
            else -> null
        }
    }
}

/**
 * The rows of the apps list for [shown], named by [name]: under one marker per letter while not
 * [searching] (a name the owner typed can start with a symbol that sorts after the letters, and
 * still files with the other symbols), as a plain list of matches while searching.
 */
fun <T> appRows(shown: List<ShownApp<T>>, searching: Boolean, name: (T) -> String, key: (T) -> String): Lettered<ShownApp<T>> =
    if (searching) {
        Lettered(shown.map { LetterRow.Item(it, key(it.item)) })
    } else {
        lettered(shown, { name(it.item) }) { key(it.item) }
    }

/** What the home quick list shows of its pins and of the apps opened lately. */
data class QuickList(val pins: List<Pin>, val history: List<String>)

/**
 * The quick list after hiding: hidden apps leave the history, while every pin stays as it is,
 * an app's or one of its shortcuts, since the owner pinned it on purpose.
 */
fun quickList(pins: List<Pin>, recents: List<String>, hidden: Set<String>): QuickList =
    QuickList(pins, recents.filter { it !in hidden })

/**
 * The [pins] that draw a row on the quick list, in order: an app's while the app is installed
 * (its key in [apps]), a place's while the place is still saved (its id in [places]), an action's
 * unless [gone] says it no longer exists. A contact's always draws, and so do a shortcut's, a
 * contact method's, a place's by a chosen way and a conversation link's, greyed with a line when
 * they cannot be opened.
 * The rows and the folded part's count both come from this, so the count never takes in a pin
 * that shows nothing.
 */
fun drawnPins(pins: List<Pin>, apps: Set<String>, places: Set<String>, gone: (Pin.Action) -> Boolean): List<Pin> =
    pins.filter { pin ->
        when (pin) {
            is Pin.App -> pin.key in apps
            is Pin.Place -> pin.id in places
            is Pin.Action -> !gone(pin)
            is Pin.Contact, is Pin.Shortcut, is Pin.Method, is Pin.PlaceWay, is Pin.ChatLink -> true
        }
    }

/**
 * Why the app [pkg]'s entry [cls] cannot be hidden, or null when it can. The launcher (either of
 * its copies, whose ids start with [launcher], at its home screen [cls]) and the phone's settings
 * app (any of [settings], the apps that open the phone's settings) stay in the lists, so the way
 * back to every choice is never hidden itself. The launcher's own apps, such as the calculator,
 * can be hidden like any other.
 */
fun hideBlocked(pkg: String, cls: String, launcher: String, settings: Set<String>): String? = when {
    (pkg == launcher || pkg.startsWith("$launcher.")) && cls == "$launcher.MainActivity" -> "this launcher cannot be hidden"
    pkg in settings -> "the phone's settings stay within reach"
    else -> null
}

/**
 * Why the app [pkg] cannot be uninstalled from its hold menu, or null when it can: an app of
 * this launcher's own ([own], the running copy's id) in the launcher's own profile ([ownProfile]),
 * such as the calculator, is the launcher itself, and uninstalling it would take the launcher too.
 * A copy in another profile is another install, and can go.
 */
fun uninstallBlocked(pkg: String, ownProfile: Boolean, own: String): String? =
    if (pkg == own && ownProfile) "part of this launcher" else null

/** Whether a pinned shortcut can be started now, and if not why. */
enum class ShortcutState { Ready, NotHome, Unreadable, Gone }

/**
 * The state of a pinned shortcut. Shortcuts can be read only while this launcher is the home
 * app ([home]), and only while the app's profile is [readable] (not paused or locked); then
 * [offered] is whether the app still offers it and [enabled] whether it has not switched it
 * off. Gone either way: the pin stays, greyed, until the owner removes it. One that cannot be
 * read now is not called gone, as it will likely be back once the profile is.
 */
fun shortcutState(home: Boolean, readable: Boolean, offered: Boolean, enabled: Boolean): ShortcutState = when {
    !home -> ShortcutState.NotHome
    !readable -> ShortcutState.Unreadable
    offered && enabled -> ShortcutState.Ready
    else -> ShortcutState.Gone
}

/** The line under a pinned shortcut that cannot be started, saying why. */
fun shortcutBlockedLine(state: ShortcutState, appName: String?): String? = when (state) {
    ShortcutState.Ready -> null
    ShortcutState.NotHome -> "opens only while this launcher is the home app"
    ShortcutState.Unreadable -> "opens once its profile is unpaused and unlocked"
    ShortcutState.Gone -> "hold to remove: ${appName ?: "the app"} no longer offers this"
}
