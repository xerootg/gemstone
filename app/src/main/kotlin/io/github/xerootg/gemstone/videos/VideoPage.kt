package io.github.xerootg.gemstone.videos

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.xerootg.gemstone.Screen
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.media.Series
import io.github.xerootg.gemstone.media.Shelf
import io.github.xerootg.gemstone.media.Video
import io.github.xerootg.gemstone.motion.HeroOrigin
import io.github.xerootg.gemstone.motion.HoldTiming
import io.github.xerootg.gemstone.music.AlbumArt
import io.github.xerootg.gemstone.music.rememberMedia
import io.github.xerootg.gemstone.ui.ItemInfo
import io.github.xerootg.gemstone.ui.ItemInfoBlock
import io.github.xerootg.gemstone.ui.ItemInfoLine
import io.github.xerootg.gemstone.ui.NoteText
import io.github.xerootg.gemstone.ui.ToolbarAction
import io.github.xerootg.gemstone.ui.GemIcon
import io.github.xerootg.gemstone.ui.GemItemPage
import io.github.xerootg.gemstone.ui.GemToolbar
import io.github.xerootg.gemstone.ui.hangFrom
import io.github.xerootg.gemstone.ui.gemUnits

// Under the toolbar, in units below its buttons: a faint line in a row 32 under them, its text
// standing 4 high in it, then what the video is about 16 under that row, its text standing 2 high.
private const val FaintTop = 28f
private const val OverviewTop = 63f

/**
 * One film or episode, as an item page: its picture behind the header, its title with its year
 * (a film) or its show (an episode) under it, play from where it was left and play from the
 * start, then how long it runs or how far the owner got and what it is about, whose web
 * addresses open in the browser. A film is read again on its own and an episode from its
 * [season], so coming back after watching shows the place reached and play resumes there; an
 * episode's play goes on through the season after it.
 */
@Composable
fun VideoPage(app: GemApp, video: Video, season: Series?, open: (Screen, HeroOrigin?) -> Unit) {
    val actions = rememberVideoActions(app, open)
    val episodes = rememberMedia(app.library, season?.id) { season?.let { videos(it.id) } }
    // A film is read again on its own, until then shown from the copy it was opened with. The
    // read is wrapped so a finished read that found nothing (a source that cannot read one
    // film, or a failed call) is told apart from one still under way.
    val reread = rememberMedia(app.library, video.id, season == null) { if (season == null) FilmRead(this.video(video.id)) else null }
    val list = episodes?.takeIf { all -> all.any { it.id == video.id } } ?: listOf(reread?.film ?: video)
    val index = list.indexOfFirst { it.id == video.id }
    val fresh = list[index]
    val episode = fresh.shelf == Shelf.Television
    // An episode plays on through its season, so play waits for the season to be read; a film
    // waits for its own read, so coming back from the player it resumes from the new place,
    // not the one it was opened with.
    val ready = if (season == null) reread != null else episodes != null
    val waiting = if (season == null) "waiting for the film to load" else "waiting for the season to load"
    HoldTiming {
        GemItemPage(
            header = fresh.title.lowercase(),
            title = fresh.title,
            subtitle = (if (episode) fresh.subtitle else fresh.line).takeIf { it.isNotEmpty() },
            picture = { AlbumArt(fresh.artwork, gemUnits(295f), placeholder = false) },
        ) {
            item {
                GemToolbar(
                    listOf(
                        ToolbarAction(
                            GemIcon.Play,
                            when {
                                !ready -> "play; $waiting"
                                fresh.resumeMs > 0 -> "play from where you left off"
                                else -> "play"
                            },
                            enabled = ready,
                        ) { actions.play(list, index) },
                        ToolbarAction(
                            GemIcon.FromStart,
                            when {
                                !ready -> "play from the start; $waiting"
                                fresh.resumeMs > 0 -> "play from the start"
                                else -> "play from the start; already plays from the start until watched partway"
                            },
                            enabled = ready && fresh.resumeMs > 0,
                        ) { actions.play(list, index, fromStart = true) },
                    ),
                    // The lines under it are placed from its foot.
                    gap = 0f,
                )
            }
            item {
                ItemInfoBlock {
                    ItemInfoLine(videoLine(if (episode) fresh.line else "", fresh.durationMs, fresh.resumeMs), FaintTop, faint = true)
                    if (fresh.overview.isNotEmpty()) NoteText(fresh.overview, ItemInfo, Modifier.hangFrom(OverviewTop, ItemInfo))
                }
            }
        }
    }
}

/** A finished read of one film: [film] is null when the source had none to give. */
private class FilmRead(val film: Video?)
