package io.github.xerootg.zunelauncher.podcasts

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import io.github.xerootg.zunelauncher.Screen
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.media.Book
import io.github.xerootg.zunelauncher.media.Podcast
import io.github.xerootg.zunelauncher.media.Shelf
import io.github.xerootg.zunelauncher.motion.HeroOrigin
import io.github.xerootg.zunelauncher.motion.HoldTiming
import io.github.xerootg.zunelauncher.motion.zuneItem
import io.github.xerootg.zunelauncher.motion.zunePress
import io.github.xerootg.zunelauncher.music.EmptyLine
import io.github.xerootg.zunelauncher.music.LoadingLine
import io.github.xerootg.zunelauncher.music.PictureRow
import io.github.xerootg.zunelauncher.music.countOf
import io.github.xerootg.zunelauncher.music.letteredPages
import io.github.xerootg.zunelauncher.music.rememberPages
import io.github.xerootg.zunelauncher.music.rememberPlace
import io.github.xerootg.zunelauncher.sources.Account
import io.github.xerootg.zunelauncher.sources.troubleLine
import io.github.xerootg.zunelauncher.ui.LetteredList
import io.github.xerootg.zunelauncher.ui.LocalPalette
import io.github.xerootg.zunelauncher.ui.ZunePivot
import io.github.xerootg.zunelauncher.ui.ZuneRow
import io.github.xerootg.zunelauncher.ui.ZuneScreen
import io.github.xerootg.zunelauncher.ui.groupLetter

/**
 * The podcasts page: a twist of podcasts and audiobooks from every server that has them, each
 * list read a page at a time as it nears its end, with a line over both for each such server
 * that cannot be read now. Until a server with them is signed in, the page is one row that
 * leads to signing in to one.
 */
@Composable
fun PodcastsScreen(app: ZuneApp, open: (Screen, HeroOrigin?) -> Unit) {
    // The servers are built off the main thread after a cold start; the page waits for them
    // rather than showing the sign-in row and then the twist in its place.
    val ready by app.sources.ready.collectAsState()
    // Followed so that adding or removing a server lays the page out again.
    app.library.offered.collectAsState().value
    if (!ready) return
    val shelves = app.library.shelves
    if (Shelf.Podcasts !in shelves && Shelf.Audiobooks !in shelves) {
        ZuneScreen("podcasts") {
            ZuneRow(
                title = "add an audiobookshelf server",
                detail = "podcasts and audiobooks come from an audiobookshelf server; tap to sign in to one",
                modifier = Modifier.zuneItem(0),
            ) { open(Screen.Account(null, Account.AUDIOBOOKSHELF), null) }
        }
        return
    }
    val actions = rememberSpokenActions(app, open)
    val troubles by app.library.troubles.collectAsState()
    val listed = troubles.filter { Shelf.Podcasts in it.shelves || Shelf.Audiobooks in it.shelves }
    val palette = LocalPalette.current
    ZuneScreen("podcasts", contentTop = 65f) {
        HoldTiming {
            ZunePivot(listOf("podcasts", "audiobooks")) { page ->
                Column(Modifier.fillMaxSize()) {
                    // Tapping a server's line asks it again at once.
                    for (problem in listed) {
                        EmptyLine(
                            "${problem.label}: ${troubleLine(problem.trouble)}",
                            Modifier.zunePress(highlight = palette.text, onClick = app.sources::retry),
                            maxLines = 2,
                        )
                    }
                    Box(Modifier.weight(1f)) {
                        if (page == 0) Podcasts(app, open, troubled = listed.isNotEmpty()) else Books(app, actions, open, troubled = listed.isNotEmpty())
                    }
                }
            }
        }
    }
}

/** Podcasts by name; tapping one opens its episodes. While a server is [troubled] its line above says why the list may be short. */
@Composable
private fun Podcasts(app: ZuneApp, open: (Screen, HeroOrigin?) -> Unit, troubled: Boolean) {
    val pages = rememberPages(app.library) { from, count -> podcastPage(from, count) }
    val list = letteredPages(pages, Podcast::sortName) { it.id.encoded } ?: return LoadingLine()
    if (list.ordered.isEmpty()) {
        if (!pages.done) LoadingLine() else if (!troubled) EmptyLine("no podcasts on your servers yet")
        return
    }
    LetteredList(list, onNearEnd = pages::more, onSeek = { letter -> pages.seek(letter) { groupLetter(it.sortName) } }) { podcast, slot ->
        val name = rememberPlace()
        val cover = rememberPlace()
        val line = listOf(podcast.author, countOf(podcast.episodeCount, "episode", "episodes")).filter { it.isNotEmpty() }.joinToString(" · ")
        PictureRow(podcast.title, line, podcast.artwork, slot, name, cover) {
            open(Screen.PodcastShow(podcast), HeroOrigin(podcast.id.encoded, name.rect, cover.rect))
        }
    }
}

/** Audiobooks by name; tapping one opens its page, holding one offers to play it. An empty list is as for [Podcasts]. */
@Composable
private fun Books(app: ZuneApp, actions: SpokenActions, open: (Screen, HeroOrigin?) -> Unit, troubled: Boolean) {
    val pages = rememberPages(app.library) { from, count -> bookPage(from, count) }
    val list = letteredPages(pages, Book::sortName) { it.id.encoded } ?: return LoadingLine()
    if (list.ordered.isEmpty()) {
        if (!pages.done) LoadingLine() else if (!troubled) EmptyLine("no audiobooks on your servers yet")
        return
    }
    LetteredList(list, onNearEnd = pages::more, onSeek = { letter -> pages.seek(letter) { groupLetter(it.sortName) } }) { book, slot ->
        val name = rememberPlace()
        val cover = rememberPlace()
        val one = listOf(book)
        PictureRow(book.title, bookLine(book), book.artwork, slot, name, cover, onLongClick = { actions.menu(one, 0) }) {
            open(Screen.Audiobook(book), HeroOrigin(book.id.encoded, name.rect, cover.rect))
        }
    }
}
