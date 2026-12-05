package io.github.xerootg.zunelauncher.media

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What the owner thinks of a song: nothing yet, liked, or disliked. */
enum class Rating {
    Neutral,
    Liked,
    Disliked,
    ;

    /** What one tap on the heart changes it to: neutral, then liked, then disliked, then neutral again. */
    fun next(): Rating = when (this) {
        Neutral -> Liked
        Liked -> Disliked
        Disliked -> Neutral
    }
}

/** Why an item's rating cannot be changed now; each is one plain line on screen. */
enum class Unratable {
    /** Only songs take a rating: a video, say, never does. */
    NotASong,

    /** The source the song comes from keeps no ratings at all. */
    KeepsNone,

    /** The song's server is signed out, or its account was removed; signing in again brings ratings back. */
    SignedOut,
}

/**
 * Every track's rating as one source last knew it. Looking one up is a hash lookup, so a screen
 * may ask for each row it draws however many songs are rated. A new value stands for any change.
 */
fun interface Ratings {
    operator fun get(id: MediaId): Rating

    companion object {
        val None = Ratings { Rating.Neutral }
    }
}

/** The ratings of a source that keeps none: every track neutral, for good. */
val NoRatings: StateFlow<Ratings> = MutableStateFlow(Ratings.None).asStateFlow()
