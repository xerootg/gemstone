package io.github.xerootg.zunelauncher.home

import io.github.xerootg.zunelauncher.media.MediaId
import io.github.xerootg.zunelauncher.media.Playable

/** What the player holds, as far as a home press cares. */
enum class Queued { Nothing, Audio, Video }

/** What a press of the phone's home button does to the launcher. */
enum class HomePressAction {
    /** Back down the stack to the home menu. */
    PopToMenu,

    /** Already on the home menu: put the quick list back behind it. */
    CloseQuickList,

    /** Open music now playing, as tapping it on the quick list does. */
    OpenNowPlaying,

    /** Nothing to do. */
    Stay,
}

/** Reads the player's state the way home's "now playing" row does: something current in a queue. */
fun queuedKind(current: Playable?, queue: List<Playable>): Queued = when {
    current == null || queue.isEmpty() -> Queued.Nothing
    current.id.kind == MediaId.Kind.Video -> Queued.Video
    else -> Queued.Audio
}

/**
 * Pressing home while the launcher is in front flips between the home menu and now playing, so
 * now playing is always one press away. Coming back from another app always lands on the menu,
 * since the owner asked for home, not for whatever was open last. A video queue never opens
 * anything from the menu: leaving the video player closes it, so there is none to go back to,
 * and a press must not start one.
 * Opening now playing only shows the screen; playback is left as it is.
 */
fun homePress(atHome: Boolean, quickListOpen: Boolean, queued: Queued, wasInFront: Boolean): HomePressAction = when {
    !atHome -> HomePressAction.PopToMenu
    quickListOpen || !wasInFront -> HomePressAction.CloseQuickList
    queued == Queued.Audio -> HomePressAction.OpenNowPlaying
    else -> HomePressAction.Stay
}
