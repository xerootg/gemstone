package io.github.xerootg.zunelauncher.automation

import io.github.xerootg.zunelauncher.data.Pin

/** What a pinned action stands for now, as far as home knows without asking any server. */
sealed interface Pinned {
    /** The action as it stands; [pinTap] decides whether a tap fires it. */
    data class Known(val action: AutomationAction) : Pinned

    /** Not fired from home: opens the automation page, for the reason in [line]. */
    data class Opens(val name: String, val line: String) : Pinned

    /** It cannot be used now (its server signed out, its list unreadable); [line] says why. */
    data class Unavailable(val name: String, val line: String) : Pinned

    /** It no longer exists; its pin should go. */
    data object Gone : Pinned
}

/** The line for a pin whose kind of action this version of the launcher does not know. */
const val UNKNOWN_KIND = "not available in this version"

/** What [pin] stands for, asked of the source its id names among [sources]. */
fun pinned(pin: Pin.Action, sources: List<ActionSource>): Pinned {
    val source = sources.firstOrNull { it.id == pin.id.substringBefore(':') } ?: return Pinned.Unavailable(pin.name, UNKNOWN_KIND)
    return source.pinned(pin.id.substringAfter(':'), pin.name)
}

/** The line under a pinned action that can be fired, when nothing has been fired lately. */
fun pinnedLine(action: AutomationAction): String =
    if (action.risk == Risk.Guarded) "${action.kind}, guarded: opens the automation page" else action.kind
