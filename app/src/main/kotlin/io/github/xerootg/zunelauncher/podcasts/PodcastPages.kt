package io.github.xerootg.zunelauncher.podcasts

import io.github.xerootg.zunelauncher.ui.baselineAt
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import io.github.xerootg.zunelauncher.Screen
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.media.Book
import io.github.xerootg.zunelauncher.media.Episode
import io.github.xerootg.zunelauncher.media.Playable
import io.github.xerootg.zunelauncher.media.Podcast
import io.github.xerootg.zunelauncher.motion.HeroOrigin
import io.github.xerootg.zunelauncher.motion.HoldTiming
import io.github.xerootg.zunelauncher.music.AlbumArt
import io.github.xerootg.zunelauncher.music.EmptyLine
import io.github.xerootg.zunelauncher.music.ListHeading
import io.github.xerootg.zunelauncher.music.SongRow
import io.github.xerootg.zunelauncher.music.countOf
import io.github.xerootg.zunelauncher.music.emptyOrTrouble
import io.github.xerootg.zunelauncher.music.rememberMedia
import io.github.xerootg.zunelauncher.ui.ItemTitle
import io.github.xerootg.zunelauncher.ui.LocalPalette
import io.github.xerootg.zunelauncher.ui.ToolbarAction
import io.github.xerootg.zunelauncher.ui.ZuneIcon
import io.github.xerootg.zunelauncher.ui.ZuneItemPage
import io.github.xerootg.zunelauncher.ui.ZuneText
import io.github.xerootg.zunelauncher.ui.ZuneToolbar
import io.github.xerootg.zunelauncher.ui.ZuneType
import io.github.xerootg.zunelauncher.ui.zuneUnits

/**
 * The lines under the toolbar on an episode's or a book's page: a faint first line (when it came
 * out, or who wrote and reads it), a second at full strength (how long it runs, or how far the
 * owner got), then the notes. Each has its own baseline, in units below the toolbar.
 */
private val FirstInfo = ZuneType.Second.copy(fontWeight = FontWeight.SemiBold, shadow = null)
private val SecondInfo = ZuneType.Message
private const val FirstInfoBaseline = 48f
private const val SecondInfoBaseline = 66f
private const val NotesBaseline = 99f

/**
 * One podcast, as an item page with a podcast's larger title: its cover behind the header, a
 * play button, and its episodes newest first. Play starts at the newest episode not yet heard
 * to the end and carries on down the list through the others not heard, each from where it was
 * left; tapping an episode opens its page, holding it offers to play it.
 */
@Composable
fun PodcastPage(app: ZuneApp, podcast: Podcast, open: (Screen, HeroOrigin?) -> Unit) {
    val actions = rememberSpokenActions(app, open)
    val episodes = rememberMedia(app.library, podcast.id) { episodes(podcast.id) }
    HoldTiming {
        ZuneItemPage(
            header = podcast.title.lowercase(),
            title = podcast.title,
            subtitle = null,
            picture = { AlbumArt(podcast.artwork, zuneUnits(295f), placeholder = false) },
            look = ItemTitle.Show,
        ) {
            val list = episodes ?: return@ZuneItemPage
            item {
                // The heading over the episodes follows the toolbar directly.
                ZuneToolbar(listOf(ToolbarAction(ZuneIcon.Play, "play the latest episodes", enabled = list.isNotEmpty()) { actions.play(unheard(list), 0) }), gap = 0f)
            }
            if (list.isEmpty()) {
                item { EmptyLine(emptyOrTrouble(app, podcast.id.source, "no episodes of this podcast yet")) }
                return@ZuneItemPage
            }
            item { ListHeading(countOf(list.size, "episode", "episodes")) }
            itemsIndexed(list, key = { _, it -> it.id.encoded }) { index, episode ->
                SongRow(episode.title, episodeLine(episode), onLongClick = { actions.menu(listOf(episode) + list.drop(index + 1).filterNot(Episode::finished), 0) }) {
                    open(Screen.PodcastEpisode(episode, podcast), null)
                }
            }
        }
    }
}

/**
 * One episode: play from where it was left, or from the start, then when it came out, how long
 * it runs or how far the owner got, and its notes. It is read again from its podcast's list,
 * so coming back after listening shows the place reached, as the server last told it: that
 * answer is shared for a few minutes, and playing asks for the place afresh.
 */
@Composable
fun EpisodePage(app: ZuneApp, episode: Episode, podcast: Podcast, open: (Screen, HeroOrigin?) -> Unit) {
    val actions = rememberSpokenActions(app, open)
    val fresh = rememberMedia(app.library, podcast.id) { episodes(podcast.id) }?.firstOrNull { it.id == episode.id } ?: episode
    val one = listOf(fresh)
    HoldTiming {
        ZuneItemPage(
            header = fresh.title.lowercase(),
            title = fresh.title,
            subtitle = null,
            picture = { AlbumArt(fresh.artwork, zuneUnits(295f), placeholder = false) },
            look = ItemTitle.Show,
        ) {
            playButtons(actions, one, fresh.resumeMs)
            info(joined(fresh.show, dateLine(fresh.publishedMs)), placeLine(fresh.resumeMs, fresh.durationMs, fresh.finished), fresh.description)
        }
    }
}

/**
 * One audiobook: its cover behind the header, the author under its title, play from where it
 * was left or from the start, who reads it and how far the owner got, then its chapters, each
 * of which plays the book from there. Read again as it opens, though the place in it is the
 * server's answer of up to a few minutes ago; playing asks for the place afresh.
 */
@Composable
fun BookPage(app: ZuneApp, book: Book, open: (Screen, HeroOrigin?) -> Unit) {
    val actions = rememberSpokenActions(app, open)
    val fresh = rememberMedia(app.library, book.id) { book(book.id) } ?: book
    val chapters = rememberMedia(app.library, book.id) { chapters(book.id) }
    val one = listOf(fresh)
    HoldTiming {
        ZuneItemPage(
            header = fresh.title.lowercase(),
            title = fresh.title,
            subtitle = null,
            picture = { AlbumArt(fresh.artwork, zuneUnits(295f), placeholder = false) },
            look = ItemTitle.Show,
        ) {
            playButtons(actions, one, fresh.resumeMs)
            val narrator = fresh.narrator.takeIf { it.isNotEmpty() }?.let { "read by $it" }.orEmpty()
            info(joined(fresh.author, narrator), placeLine(fresh.resumeMs, fresh.durationMs, fresh.finished))
            val list = chapters ?: return@ZuneItemPage
            if (list.isEmpty()) return@ZuneItemPage
            item { ListHeading(countOf(list.size, "chapter", "chapters")) }
            itemsIndexed(list, key = { index, _ -> index }) { _, chapter ->
                SongRow(chapter.title, chapterDetail(chapter), onLongClick = null) { actions.play(one, 0, startMs = chapter.startMs) }
            }
        }
    }
}

/** Play from where it was left and play from the start; the second is greyed until there is a place to start over from. */
private fun LazyListScope.playButtons(actions: SpokenActions, one: List<Playable>, resumeMs: Long) {
    item {
        ZuneToolbar(
            listOf(
                ToolbarAction(ZuneIcon.Play, if (resumeMs > 0) "play from where you left off" else "play") { actions.play(one, 0) },
                ToolbarAction(
                    ZuneIcon.FromStart,
                    if (resumeMs > 0) "play from the start" else "play from the start; already plays from the start until heard partway",
                    enabled = resumeMs > 0,
                ) { actions.play(one, 0, startMs = 0) },
            ),
            // The lines under it are placed from its foot.
            gap = 0f,
        )
    }
}

/** The information lines and notes under the toolbar, each at its own place; an empty one leaves its place empty. */
private fun LazyListScope.info(first: String, second: String, notes: String = "") {
    item {
        Box(Modifier.fillMaxWidth().padding(horizontal = zuneUnits(8f))) {
            if (first.isNotEmpty()) {
                ZuneText(first, FirstInfo, Modifier.baselineAt(FirstInfoBaseline), color = LocalPalette.current.text.copy(alpha = 0.6f))
            }
            if (second.isNotEmpty()) ZuneText(second, SecondInfo, Modifier.baselineAt(SecondInfoBaseline))
            if (notes.isNotEmpty()) ZuneText(notes, ZuneType.Message, Modifier.baselineAt(NotesBaseline), maxLines = Int.MAX_VALUE)
        }
    }
}
