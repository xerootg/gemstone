package io.github.xerootg.zunelauncher.videos

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import io.github.xerootg.zunelauncher.Screen
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.media.Video
import io.github.xerootg.zunelauncher.motion.HeroOrigin
import io.github.xerootg.zunelauncher.motion.LocalTransition
import io.github.xerootg.zunelauncher.motion.rememberHold
import io.github.xerootg.zunelauncher.motion.zuneHold
import io.github.xerootg.zunelauncher.motion.zuneItem
import io.github.xerootg.zunelauncher.music.AlbumArt
import io.github.xerootg.zunelauncher.music.EmptyLine
import io.github.xerootg.zunelauncher.music.RowText
import io.github.xerootg.zunelauncher.music.brightenWith
import io.github.xerootg.zunelauncher.music.rememberMedia
import io.github.xerootg.zunelauncher.ui.LetteredList
import io.github.xerootg.zunelauncher.ui.LocalPalette
import io.github.xerootg.zunelauncher.ui.TitleSlotTop
import io.github.xerootg.zunelauncher.ui.ZuneRow
import io.github.xerootg.zunelauncher.ui.ZuneScreen
import io.github.xerootg.zunelauncher.ui.ZuneType
import io.github.xerootg.zunelauncher.ui.lettered
import io.github.xerootg.zunelauncher.ui.zuneUnits

/**
 * The videos on the phone by name, under letter tiles. Tapping one plays the list from it in
 * the player. Without access the page shows one row that asks for it; with access to only the
 * videos the owner picked, a row on top says so and lets them pick again.
 */
@Composable
fun VideosScreen(app: ZuneApp, requestAccess: () -> Unit, open: (Screen, HeroOrigin?) -> Unit) {
    val source = app.localMedia
    val access by source.access.collectAsState()
    // Its own tall picture rows start at the title slot; it is not a plain list page.
    ZuneScreen("videos", contentTop = TitleSlotTop) {
        if (!access.video) {
            ZuneRow(
                title = "allow video access",
                detail = "needed to list the videos on this phone",
                modifier = Modifier.zuneItem(0),
                onClick = requestAccess,
            )
            return@ZuneScreen
        }
        if (access.videoLimited) {
            ZuneRow(
                title = "showing the videos you picked",
                detail = "tap to pick others, or to allow all videos",
                modifier = Modifier.zuneItem(0),
                onClick = requestAccess,
            )
        }
        val list = rememberMedia(source) { lettered(videos(), Video::title) { it.id.encoded } } ?: return@ZuneScreen
        if (list.ordered.isEmpty()) {
            EmptyLine(if (access.videoLimited) "no videos among what you picked" else "no videos on this phone yet")
            return@ZuneScreen
        }
        // Once this page is on its way out the player is already coming; starting videos again
        // from here would hand the one player a second set it never opened.
        val departing = LocalTransition.current.departing
        LetteredList(list, Modifier.weight(1f)) { video, slot ->
            VideoRow(video, slot) {
                if (departing) return@VideoRow
                app.playback.playVideos(list.ordered, list.ordered.indexOf(video))
                open(Screen.VideoPlayer, null)
            }
        }
    }
}

/**
 * A video in the look of an album row: its picture at the left, cropped square, the name in
 * bold and how long it runs. Held, the name glows and the length brightens. Without a picture
 * the name stands in a faint square, as an album's does.
 */
@Composable
private fun VideoRow(video: Video, modifier: Modifier, onClick: () -> Unit) {
    val palette = LocalPalette.current
    val hold = rememberHold()
    Row(modifier.fillMaxWidth().height(zuneUnits(132f)).zuneHold(hold, onLongClick = null, onClick = onClick)) {
        AlbumArt(video.artwork, zuneUnits(128f), Modifier.padding(top = zuneUnits(2f))) {
            RowText(
                video.title,
                ZuneType.BigLight,
                palette.text,
                Modifier.align(Alignment.BottomStart).padding(zuneUnits(6f)),
                maxLines = 2,
            )
        }
        Column(Modifier.padding(start = zuneUnits(8f), top = zuneUnits(2f))) {
            RowText(
                video.title,
                ZuneType.NameTight,
                palette.text,
                Modifier.heightIn(max = zuneUnits(35f)).clipToBounds(),
                maxLines = 2,
                glow = hold::level,
            )
            RowText(lengthLine(video.durationMs), ZuneType.Line, palette.text, Modifier.brightenWith(hold))
        }
    }
}
