package io.github.xerootg.zunelauncher.home

import io.github.xerootg.zunelauncher.media.PlayState

/** What home can tell about the music there is to play, for the line under "music" and the strip's button. */
enum class MusicReach(
    /** The line under "music" while nothing is queued, if any. */
    val line: String?,
) {
    /** Not known yet: the sources have not answered. */
    Unknown(null),

    /** Some source has music. */
    Some(null),

    /** Music could be read, and there is none. */
    None("no music to play yet"),

    /** Nothing that lists music can be read, so an empty library says nothing. */
    NoAccess("allow music access"),
}

/**
 * Reads whether any source has music ([any]) against whether any source that lists music can be
 * read ([readable]), each null until known. "None" is claimed only when music could be read.
 */
fun musicReach(any: Boolean?, readable: Boolean?): MusicReach = when {
    any == true -> MusicReach.Some
    readable == false -> MusicReach.NoAccess
    any == false && readable == true -> MusicReach.None
    else -> MusicReach.Unknown
}

/** The strip's play button: whether it can be used, and what a screen reader says it does. */
data class StripState(val enabled: Boolean, val description: String)

/** What the strip's play button does now, with an audio queue held or not ([audio]). */
fun stripState(audio: Boolean, state: PlayState, reach: MusicReach): StripState = when {
    audio && (state == PlayState.Playing || state == PlayState.Buffering) -> StripState(true, "pause")
    audio -> StripState(true, "play")
    reach == MusicReach.NoAccess -> StripState(true, "allow music access")
    else -> StripState(reach != MusicReach.None, "shuffle all music")
}
