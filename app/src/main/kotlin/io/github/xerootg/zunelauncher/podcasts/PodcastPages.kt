package io.github.xerootg.zunelauncher.podcasts

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.xerootg.zunelauncher.offline.KeptGroup
import io.github.xerootg.zunelauncher.offline.keepButton
import io.github.xerootg.zunelauncher.offline.rememberOnPhone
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
import io.github.xerootg.zunelauncher.music.ToolbarGapRoom
import io.github.xerootg.zunelauncher.music.countOf
import io.github.xerootg.zunelauncher.music.emptyOrTrouble
import io.github.xerootg.zunelauncher.music.rememberMedia
import io.github.xerootg.zunelauncher.ui.ItemInfo
import io.github.xerootg.zunelauncher.ui.ItemInfoBlock
import io.github.xerootg.zunelauncher.ui.ItemInfoLine
import io.github.xerootg.zunelauncher.ui.ItemTitle
import io.github.xerootg.zunelauncher.ui.LocalPalette
import io.github.xerootg.zunelauncher.ui.NoteText
import io.github.xerootg.zunelauncher.ui.Shaded
import io.github.xerootg.zunelauncher.ui.ToolbarAction
import io.github.xerootg.zunelauncher.ui.TypeRule
import io.github.xerootg.zunelauncher.ui.WrapScrollText
import io.github.xerootg.zunelauncher.ui.ZuneIcon
import io.github.xerootg.zunelauncher.ui.ZuneItemPage
import io.github.xerootg.zunelauncher.ui.ZuneToolbar
import io.github.xerootg.zunelauncher.ui.ZuneType
import io.github.xerootg.zunelauncher.ui.hangFrom
import io.github.xerootg.zunelauncher.ui.rememberWrapLines
import io.github.xerootg.zunelauncher.ui.zuneUnits

/**
 * The lines under the toolbar on an episode's or a book's page, all in one semibold size, each in
 * a 17-unit row: a faint line (when it came out, or who reads it), a line at full strength (how
 * long it runs, or how far the owner got), then an episode's notes. Each hangs at its own place,
 * in units below the toolbar's buttons: the rows start 32 under them, the notes 16 under the
 * second row, and the text in each row stands 2 units high in it, the faint line's 4 (on a
 * book's page too).
 */
private const val EpisodeFaintTop = 28f
private const val EpisodePlaceTop = 47f
private const val NotesTop = 80f

/**
 * A book's lines under the toolbar: its author, large and bold, in a 27-unit row 32 under the
 * buttons, then the faint line and, after a 16-unit gap, the place line, each in a 17-unit row.
 * The block ends with the place row; the chapters' heading hangs 16 units below it.
 */
private val Author = ZuneType.InfoMain.copy(shadow = Shaded)
private const val AuthorTop = 32f
private const val BookFaintTop = 55f
private const val BookPlaceTop = 90f
private const val BookInfoRoom = 109f

/** How many episodes keeping a podcast keeps: its newest not yet heard to the end, so one tap never fetches a whole back catalogue. */
private const val ShowKeeps = 10

/**
 * One podcast, as an item page: its title with its author under it, its cover behind the header,
 * a play button and a keep button, and its episodes newest first. Play starts at the newest
 * episode not yet heard to the end and carries on down the list through the others not heard,
 * each from where it was left; keep keeps the newest of those on the phone. Tapping an episode
 * opens its page, holding it offers to play or keep it.
 */
@Composable
fun PodcastPage(app: ZuneApp, podcast: Podcast, open: (Screen, HeroOrigin?) -> Unit) {
    val actions = rememberSpokenActions(app, open)
    val episodes = rememberMedia(app.library, podcast.id) { episodes(podcast.id) }
    val onPhone = app.offline.rememberOnPhone()
    val keep = app.offline.keepButton(
        KeptGroup(podcast.id.encoded, podcast.title, podcast.author, podcast.artwork),
        episodes.orEmpty().filterNot(Episode::finished).take(ShowKeeps),
        nothing = when {
            episodes == null -> null
            episodes.isEmpty() -> "no episodes yet"
            else -> "every episode is heard"
        },
    )
    HoldTiming {
        ZuneItemPage(
            header = podcast.title.lowercase(),
            title = podcast.title,
            subtitle = podcast.author.takeIf { it.isNotEmpty() },
            picture = { AlbumArt(podcast.artwork, zuneUnits(295f), placeholder = false) },
        ) {
            val list = episodes ?: return@ZuneItemPage
            item {
                // The heading over the episodes, or the empty line, stands in the toolbar's own gap.
                ZuneToolbar(listOf(ToolbarAction(ZuneIcon.Play, "play the latest episodes", enabled = list.isNotEmpty()) { actions.play(unheard(list), 0) }, keep), gap = 0f)
            }
            if (list.isEmpty()) {
                item { EmptyLine(emptyOrTrouble(app, podcast.id.source, "no episodes of this podcast yet")) }
                return@ZuneItemPage
            }
            item { ListHeading(countOf(list.size, "episode", "episodes"), room = ToolbarGapRoom) }
            itemsIndexed(list, key = { _, it -> it.id.encoded }) { index, episode ->
                SongRow(episode.title, episodeLine(episode), onPhone = onPhone(episode.id), onLongClick = { actions.menu(listOf(episode) + list.drop(index + 1).filterNot(Episode::finished), 0) }) {
                    open(Screen.PodcastEpisode(episode, podcast), null)
                }
            }
        }
    }
}

/**
 * One episode: its title large and light on up to two lines, play from where it was left or from
 * the start, then when it came out and its show, how long it runs or how far the owner got, and
 * its notes, whose web addresses open in the browser. It is read again from its podcast's list,
 * so coming back after listening shows the place reached, as the server last told it: that
 * answer is shared for a few minutes, and playing asks for the place afresh.
 */
@Composable
fun EpisodePage(app: ZuneApp, episode: Episode, podcast: Podcast, open: (Screen, HeroOrigin?) -> Unit) {
    val actions = rememberSpokenActions(app, open)
    val fresh = rememberMedia(app.library, podcast.id) { episodes(podcast.id) }?.firstOrNull { it.id == episode.id } ?: episode
    val one = listOf(fresh)
    val keep = app.offline.keepButton(null, one)
    HoldTiming {
        ZuneItemPage(
            header = fresh.title.lowercase(),
            title = fresh.title,
            subtitle = null,
            picture = { AlbumArt(fresh.artwork, zuneUnits(295f), placeholder = false) },
            look = ItemTitle.Episode,
        ) {
            playButtons(actions, one, fresh.resumeMs, keep)
            item {
                ItemInfoBlock {
                    // The date leads, so a long show name, which the header already carries, is what the
                    // screen's edge cuts.
                    ItemInfoLine(joined(dateLine(fresh.publishedMs), fresh.show), EpisodeFaintTop, faint = true)
                    ItemInfoLine(placeLine(fresh.resumeMs, fresh.durationMs, fresh.finished), EpisodePlaceTop)
                    if (fresh.description.isNotEmpty()) NoteText(fresh.description, ItemInfo, Modifier.hangFrom(NotesTop, ItemInfo))
                }
            }
        }
    }
}

/**
 * One audiobook: its title large and light on up to two lines, its cover behind the header, play
 * from where it was left or from the start, its author, who reads it and how far the owner got,
 * then its chapters, each
 * of which plays the book from there. Read again as it opens, though the place in it is the
 * server's answer of up to a few minutes ago; playing asks for the place afresh.
 */
@Composable
fun BookPage(app: ZuneApp, book: Book, open: (Screen, HeroOrigin?) -> Unit) {
    val actions = rememberSpokenActions(app, open)
    val fresh = rememberMedia(app.library, book.id) { book(book.id) } ?: book
    val chapters = rememberMedia(app.library, book.id) { chapters(book.id) }
    val one = listOf(fresh)
    val keep = app.offline.keepButton(null, one)
    HoldTiming {
        ZuneItemPage(
            header = fresh.title.lowercase(),
            title = fresh.title,
            subtitle = null,
            picture = { AlbumArt(fresh.artwork, zuneUnits(295f), placeholder = false) },
            look = ItemTitle.Book,
        ) {
            playButtons(actions, one, fresh.resumeMs, keep)
            item {
                ItemInfoBlock(Modifier.height(zuneUnits(BookInfoRoom))) {
                    // One line; a long one, such as two authors, scrolls to show the rest.
                    if (fresh.author.isNotEmpty()) {
                        BoxWithConstraints {
                            val lines = rememberWrapLines(fresh.author, Author, maxWidth, maxLines = 1)
                            val baseline = TypeRule.baselineBelow(AuthorTop, Author.fontSize.value)
                            WrapScrollText(lines, fresh.author, Author, LocalPalette.current.text, baseline, pitch = 0f)
                        }
                    }
                    ItemInfoLine(fresh.narrator.takeIf { it.isNotEmpty() }?.let { "read by $it" }.orEmpty(), BookFaintTop, faint = true)
                    ItemInfoLine(placeLine(fresh.resumeMs, fresh.durationMs, fresh.finished), BookPlaceTop)
                }
            }
            val list = chapters ?: return@ZuneItemPage
            if (list.isEmpty()) return@ZuneItemPage
            item { ListHeading(countOf(list.size, "chapter", "chapters")) }
            itemsIndexed(list, key = { index, _ -> index }) { _, chapter ->
                SongRow(chapter.title, chapterDetail(chapter), onLongClick = null) { actions.play(one, 0, startMs = chapter.startMs) }
            }
        }
    }
}

/**
 * Play from where it was left, play from the start, and [keep]; the second is greyed until there
 * is a place to start over from.
 */
private fun LazyListScope.playButtons(actions: SpokenActions, one: List<Playable>, resumeMs: Long, keep: ToolbarAction) {
    item {
        ZuneToolbar(
            listOf(
                ToolbarAction(ZuneIcon.Play, if (resumeMs > 0) "play from where you left off" else "play") { actions.play(one, 0) },
                ToolbarAction(
                    ZuneIcon.FromStart,
                    if (resumeMs > 0) "play from the start" else "play from the start; already plays from the start until heard partway",
                    enabled = resumeMs > 0,
                ) { actions.play(one, 0, startMs = 0) },
                keep,
            ),
            // The lines under it are placed from its foot.
            gap = 0f,
        )
    }
}

