package io.github.xerootg.zunelauncher.music

import io.github.xerootg.zunelauncher.media.MediaSource
import io.github.xerootg.zunelauncher.media.Playable
import io.github.xerootg.zunelauncher.media.Rating
import io.github.xerootg.zunelauncher.ui.MenuAction
import io.github.xerootg.zunelauncher.ui.OverlayState

/**
 * The like and dislike entries of a song's long-press menu. Each sets the rating the heart on
 * now playing would step to; on a song already liked or disliked the matching entry takes the
 * rating away again. A song that cannot be rated now has both greyed, saying why.
 */
fun ratingActions(source: MediaSource, saver: RatingSaver, overlay: OverlayState, song: Playable): List<MenuAction> {
    val rating = saver.shown(song.id, source.ratings.value)
    val blocked = source.unratable(song.id)?.let(::unratableLine)
    return listOf(
        MenuAction(if (rating == Rating.Liked) "unlike" else "like", blocked) {
            rate(saver, overlay, song, if (rating == Rating.Liked) Rating.Neutral else Rating.Liked, again = false)
        },
        MenuAction(if (rating == Rating.Disliked) "undo dislike" else "dislike", blocked) {
            rate(saver, overlay, song, if (rating == Rating.Disliked) Rating.Neutral else Rating.Disliked, again = false)
        },
    )
}

// A rating that does not save says so in a menu of its own, with a way to try again, but only
// when no other menu is open by then: a slow server's answer never takes the place of one the
// owner has since opened. Nothing is tried again unasked; trying again asks a server that has
// just failed afresh rather than taking its last failure as the answer.
private fun rate(saver: RatingSaver, overlay: OverlayState, song: Playable, rating: Rating, again: Boolean) {
    saver.set(song.id, rating, again) { trouble ->
        if (overlay.actions == null) {
            overlay.show(notSavedLine(trouble), listOf(MenuAction("try again") { rate(saver, overlay, song, rating, again = true) }))
        }
    }
}
