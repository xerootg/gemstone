package io.github.xerootg.zunelauncher.scrobbling

import io.github.xerootg.zunelauncher.media.ArtistNames
import kotlinx.serialization.Serializable

/**
 * One song as it goes to ListenBrainz: exactly the fields that are sent, and nothing else, since
 * a listen waiting to be sent is written to the phone as it is. [listenedAt] is when the play
 * began, in seconds since 1970 (UTC); a playing-now report leaves it out.
 */
@Serializable
data class Listen(
    val track: String,
    val artist: String,
    val album: String? = null,
    val durationMs: Long? = null,
    val listenedAt: Long? = null,
)

/** What kind of audio an item is, for the choice that decides whether it is reported. */
enum class Reported { Music, Podcast, Audiobook }

/**
 * The item the player is on, as far as reporting goes: the [source] it comes from (the source
 * part of its media id), its [kind], and what a listen says of it. [durationMs] is zero when
 * nobody knows the length.
 */
data class PlayedItem(
    val source: String,
    val kind: Reported,
    val track: String,
    val artist: String,
    val album: String?,
    val durationMs: Long,
) {
    /**
     * The listen for this item heard from [startedAtMs] (wall clock), or null when it cannot be
     * sent: ListenBrainz needs both a song name and an artist. A name that only stands in for a
     * missing one ("unknown", "[Unknown Artist]"; see [ArtistNames.placeholder]) is no name: as
     * the song or the artist it would put a listen by nobody on the profile, so nothing is
     * reported, and as the album it is left out.
     */
    fun listen(startedAtMs: Long?): Listen? {
        val name = track.trim()
        val by = artist.trim()
        if (ArtistNames.placeholder(name) || ArtistNames.placeholder(by)) return null
        return Listen(
            track = name,
            artist = by,
            album = album?.trim()?.takeUnless(ArtistNames::placeholder),
            durationMs = durationMs.takeIf { it > 0 },
            listenedAt = startedAtMs?.let { it / 1000 },
        )
    }
}
