package io.github.xerootg.zunelauncher.videos

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.xerootg.zunelauncher.media.Series
import io.github.xerootg.zunelauncher.media.Video
import io.github.xerootg.zunelauncher.music.PictureRow
import io.github.xerootg.zunelauncher.music.Place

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
