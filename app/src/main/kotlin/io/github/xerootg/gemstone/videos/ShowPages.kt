package io.github.xerootg.gemstone.videos

import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.xerootg.gemstone.Screen
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.media.Series
import io.github.xerootg.gemstone.motion.HeroOrigin
import io.github.xerootg.gemstone.motion.HoldTiming
import io.github.xerootg.gemstone.music.AlbumArt
import io.github.xerootg.gemstone.music.EmptyLine
import io.github.xerootg.gemstone.music.ListHeading
import io.github.xerootg.gemstone.music.ToolbarGapRoom
import io.github.xerootg.gemstone.music.countOf
import io.github.xerootg.gemstone.music.emptyOrTrouble
import io.github.xerootg.gemstone.music.rememberMedia
import io.github.xerootg.gemstone.music.rememberPlace
import io.github.xerootg.gemstone.ui.ToolbarAction
import io.github.xerootg.gemstone.ui.GemIcon
import io.github.xerootg.gemstone.ui.GemItemPage
import io.github.xerootg.gemstone.ui.GemToolbar
import io.github.xerootg.gemstone.ui.gemUnits

/** One show, as an item page: its poster behind the header, and its seasons. */
@Composable
fun ShowPage(app: GemApp, show: Series, open: (Screen, HeroOrigin?) -> Unit) {
    val seasons = rememberMedia(app.library, show.id) { seasons(show.id) }
    HoldTiming {
        GemItemPage(
            header = show.title.lowercase(),
            title = show.title,
            // An empty line until the seasons are counted, so the list does not jump down.
            subtitle = seasons?.let { countOf(it.size, "season", "seasons") } ?: "",
            picture = { AlbumArt(show.artwork, gemUnits(295f), placeholder = false) },
        ) {
            val list = seasons ?: return@GemItemPage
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
 * a play button for the whole season, and its episodes. Tapping an episode opens its page; its
 * corner button plays the season on from it: that episode from where it was left, the ones after
 * it from their starts.
 */
@Composable
fun SeasonPage(app: GemApp, season: Series, show: Series, open: (Screen, HeroOrigin?) -> Unit) {
    val actions = rememberVideoActions(app, open)
    val episodes = rememberMedia(app.library, season.id) { videos(season.id) }
    HoldTiming {
        GemItemPage(
            header = season.title.lowercase(),
            title = season.title,
            subtitle = show.title,
            picture = { AlbumArt(season.artwork ?: show.artwork, gemUnits(295f), placeholder = false) },
        ) {
            val list = episodes ?: return@GemItemPage
            item {
                // The heading over the episodes, or the empty line, stands in the toolbar's own gap.
                GemToolbar(listOf(ToolbarAction(GemIcon.Play, "play the season", enabled = list.isNotEmpty()) { actions.play(list, 0) }), gap = 0f)
            }
            if (list.isEmpty()) {
                item { EmptyLine(emptyOrTrouble(app, season.id.source, "no episodes of this season on the server")) }
                return@GemItemPage
            }
            item { ListHeading(countOf(list.size, "episode", "episodes"), room = ToolbarGapRoom) }
            itemsIndexed(list, key = { _, it -> it.id.encoded }) { index, episode ->
                val name = rememberPlace()
                val cover = rememberPlace()
                VideoRow(episode, Modifier, name, cover, onPlay = { actions.play(list, index) }, onLongClick = { actions.menu(list, index) }) {
                    open(Screen.VideoDetail(episode, season), HeroOrigin(episode.id.encoded, name.rect, cover.rect))
                }
            }
        }
    }
}
