package io.github.xerootg.zunelauncher.videos

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import io.github.xerootg.zunelauncher.media.Series
import io.github.xerootg.zunelauncher.media.Video
import io.github.xerootg.zunelauncher.motion.rememberHold
import io.github.xerootg.zunelauncher.motion.zuneHold
import io.github.xerootg.zunelauncher.music.AlbumArt
import io.github.xerootg.zunelauncher.music.Place
import io.github.xerootg.zunelauncher.music.RowText
import io.github.xerootg.zunelauncher.music.brightenWith
import io.github.xerootg.zunelauncher.music.trackPlace
import io.github.xerootg.zunelauncher.ui.LocalPalette
import io.github.xerootg.zunelauncher.ui.ZuneType
import io.github.xerootg.zunelauncher.ui.zuneUnits

/** A video in the look of an album row; see [PictureRow]. */
@Composable
fun VideoRow(video: Video, modifier: Modifier, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    PictureRow(video.title, videoLine(video.line, video.durationMs, video.resumeMs), video.artwork, modifier, onLongClick = onLongClick, onClick = onClick)
}

/** A show or a season in the look of an album row; [name] and [cover] record where they sit, for the next page's header to grow out of. */
@Composable
fun SeriesRow(series: Series, name: Place, cover: Place, modifier: Modifier = Modifier, onClick: () -> Unit) {
    PictureRow(series.title, series.line, series.artwork, modifier, name, cover, onClick = onClick)
}

/**
 * The album-row look for videos: the picture at the left, cropped square, the name in bold and
 * its [detail] line. Held, the name glows and the detail brightens. Without a picture the name
 * stands in a faint square, as an album's does.
 */
@Composable
private fun PictureRow(
    title: String,
    detail: String,
    artwork: String?,
    modifier: Modifier,
    name: Place? = null,
    cover: Place? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val palette = LocalPalette.current
    val hold = rememberHold()
    Row(modifier.fillMaxWidth().height(zuneUnits(132f)).zuneHold(hold, onLongClick, onClick)) {
        Box(Modifier.padding(top = zuneUnits(2f)).then(if (cover != null) Modifier.trackPlace(cover) else Modifier)) {
            AlbumArt(artwork, zuneUnits(128f)) {
                RowText(title, ZuneType.BigLight, palette.text, Modifier.align(Alignment.BottomStart).padding(zuneUnits(6f)), maxLines = 2)
            }
        }
        Column(Modifier.padding(start = zuneUnits(8f), top = zuneUnits(2f))) {
            RowText(
                title,
                ZuneType.NameTight,
                palette.text,
                Modifier.heightIn(max = zuneUnits(35f)).clipToBounds().then(if (name != null) Modifier.trackPlace(name) else Modifier),
                maxLines = 2,
                glow = hold::level,
            )
            RowText(detail, ZuneType.Line, palette.text, Modifier.brightenWith(hold))
        }
    }
}
