package io.github.xerootg.zunelauncher.videos

import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import io.github.xerootg.zunelauncher.Screen
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.media.Series
import io.github.xerootg.zunelauncher.motion.HeroOrigin
import io.github.xerootg.zunelauncher.motion.HoldTiming
import io.github.xerootg.zunelauncher.music.AlbumArt
import io.github.xerootg.zunelauncher.music.EmptyLine
import io.github.xerootg.zunelauncher.music.ListHeading
import io.github.xerootg.zunelauncher.music.countOf
import io.github.xerootg.zunelauncher.music.rememberMedia
import io.github.xerootg.zunelauncher.music.rememberPlace
import io.github.xerootg.zunelauncher.sources.troubleLine
import io.github.xerootg.zunelauncher.ui.ToolbarAction
import io.github.xerootg.zunelauncher.ui.ZuneIcon
import io.github.xerootg.zunelauncher.ui.ZuneItemPage
import io.github.xerootg.zunelauncher.ui.ZuneToolbar
import io.github.xerootg.zunelauncher.ui.zuneUnits

/** One show, as an item page: its poster behind the header, and its seasons. */
@Composable
fun ShowPage(app: ZuneApp, show: Series, open: (Screen, HeroOrigin?) -> Unit) {
    val seasons = rememberMedia(app.library, show.id) { seasons(show.id) }
    HoldTiming {
        ZuneItemPage(
            header = show.title.lowercase(),
            title = show.title,
            // An empty line until the seasons are counted, so the list does not jump down.
            subtitle = seasons?.let { countOf(it.size, "season", "seasons") } ?: "",
            picture = { AlbumArt(show.artwork, zuneUnits(295f), placeholder = false) },
        ) {
            val list = seasons ?: return@ZuneItemPage
            if (list.isEmpty()) item { EmptyLine(emptyOrTrouble(app, show.id.source, "no seasons of this show on the server")) }
            items(list, key = { it.id.encoded }) { season ->
                val name = rememberPlace()
                val cover = rememberPlace()
                SeriesRow(season, name, cover) { open(Screen.VideoSeason(season, show), HeroOrigin(season.id.encoded, name.rect, cover.rect)) }
            }
        }
    }
}

/**
 * One season, as an item page: its picture behind the header, the show's name under its own,
 * a play button for the whole season, and its episodes. Tapping an episode plays the season on
 * from it: that episode from where it was left, the ones after it from their starts.
 */
@Composable
fun SeasonPage(app: ZuneApp, season: Series, show: Series, open: (Screen, HeroOrigin?) -> Unit) {
    val actions = rememberVideoActions(app, open)
    val episodes = rememberMedia(app.library, season.id) { videos(season.id) }
    HoldTiming {
        ZuneItemPage(
            header = season.title.lowercase(),
            title = season.title,
            subtitle = show.title,
            picture = { AlbumArt(season.artwork ?: show.artwork, zuneUnits(295f), placeholder = false) },
        ) {
            val list = episodes ?: return@ZuneItemPage
            item {
                ZuneToolbar(listOf(ToolbarAction(ZuneIcon.Play, "play the season", enabled = list.isNotEmpty()) { actions.play(list, 0) }))
            }
            if (list.isEmpty()) {
                item { EmptyLine(emptyOrTrouble(app, season.id.source, "no episodes of this season on the server")) }
                return@ZuneItemPage
            }
            item { ListHeading(countOf(list.size, "episode", "episodes")) }
            itemsIndexed(list, key = { _, it -> it.id.encoded }) { index, episode ->
                VideoRow(episode, Modifier, onLongClick = { actions.menu(list, index) }) { actions.play(list, index) }
            }
        }
    }
}

/**
 * What an empty list inside one server's item says: why the server cannot be read, when it
 * cannot, since then the list is empty for that reason and not because the item has nothing.
 */
@Composable
private fun emptyOrTrouble(app: ZuneApp, source: String, empty: String): String {
    val troubles by app.library.troubles.collectAsState()
    return troubles.firstOrNull { it.source == source }?.let { troubleLine(it.trouble) } ?: empty
}
