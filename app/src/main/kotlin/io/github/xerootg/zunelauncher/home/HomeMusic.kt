package io.github.xerootg.zunelauncher.home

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

    /** Nothing that lists music can be read, and a source that would is in trouble, as a server that is down. */
    Unreachable("can't reach your music"),
}

/**
 * Reads whether any source has music ([any]) against whether any source that lists music can be
 * read ([readable]), each null until known, and whether one that lists music is in trouble
 * ([troubled]). "None" is claimed only when music could be read; with nothing readable, a source
 * in trouble is the likelier reason, so it is named before access.
 */
fun musicReach(any: Boolean?, readable: Boolean?, troubled: Boolean = false): MusicReach = when {
    any == true -> MusicReach.Some
    readable == false && troubled -> MusicReach.Unreachable
    readable == false -> MusicReach.NoAccess
    any == false && readable == true -> MusicReach.None
    else -> MusicReach.Unknown
}

/**
 * The strip's play button: whether it can be used, what a screen reader says it does, and whether
 * it shows the pause mark rather than the play mark.
 */
data class StripState(val enabled: Boolean, val description: String, val pauses: Boolean = false)

/**
 * What the strip's play button does now, with an audio queue held or not ([audio]). [ongoing] is
 * whether play is asked for and will be heard, as the transport's own button reads it, so a queue
 * held back for a moment by another app still shows pause, which is what a tap does.
 */
fun stripState(audio: Boolean, ongoing: Boolean, reach: MusicReach): StripState = when {
    audio && ongoing -> StripState(true, "pause", pauses = true)
    audio -> StripState(true, "play")
    reach == MusicReach.NoAccess -> StripState(true, "allow music access")
    reach == MusicReach.Unreachable -> StripState(true, "see why your music can't be reached")
    else -> StripState(reach != MusicReach.None, "shuffle all music")
}
