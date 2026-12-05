package io.github.xerootg.zunelauncher.music

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import io.github.xerootg.zunelauncher.media.MediaId
import io.github.xerootg.zunelauncher.media.Rating
import io.github.xerootg.zunelauncher.media.Ratings
import io.github.xerootg.zunelauncher.media.Unratable
import kotlinx.coroutines.flow.StateFlow
import io.github.xerootg.zunelauncher.ui.RoundButton
import io.github.xerootg.zunelauncher.ui.RoundSpec
import io.github.xerootg.zunelauncher.ui.ZuneIcon

/**
 * The heart beside shuffle and repeat: the current song's rating, stepped on by each tap. A
 * tap shows its new look at once while [saver] saves it, and taps made meanwhile step on from
 * the look shown; how a save went is the saver's to say.
 *
 * A song that cannot be rated now shows the heart greyed; [unratable] says why, and the page
 * shows the same line.
 */
@Composable
fun RatingButton(saver: RatingSaver, ratings: StateFlow<Ratings>, id: MediaId, unratable: Unratable?, modifier: Modifier = Modifier) {
    val pending by saver.pending.collectAsState()
    val held by ratings.collectAsState()
    val shown = saver.shown(id, held, pending)
    RoundButton(
        when (shown) {
            Rating.Neutral -> ZuneIcon.Heart
            Rating.Liked -> ZuneIcon.HeartFull
            Rating.Disliked -> ZuneIcon.HeartBroken
        },
        RoundSpec.Control,
        modifier.semantics { stateDescription = ratingState(shown) },
        enabled = unratable == null,
        iconAlpha = if (shown == Rating.Neutral) 0.25f else 1f,
        ringAlpha = 0.6f,
        description = unratable?.let { "rating; ${unratableLine(it)}" } ?: "rating: tap for like, dislike, or neither",
    ) {
        // Read afresh rather than from the last drawing, so two taps inside one frame step
        // twice, and a save that ended since steps on from what it saved.
        saver.set(id, saver.shown(id, ratings.value).next())
    }
}

/** How a screen reader says the rating. */
private fun ratingState(rating: Rating) = when (rating) {
    Rating.Neutral -> "not rated"
    Rating.Liked -> "liked"
    Rating.Disliked -> "disliked"
}
