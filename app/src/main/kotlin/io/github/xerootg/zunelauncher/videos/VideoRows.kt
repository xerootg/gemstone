package io.github.xerootg.zunelauncher.videos

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.xerootg.zunelauncher.media.Series
import io.github.xerootg.zunelauncher.media.Video
import io.github.xerootg.zunelauncher.music.PictureRow
import io.github.xerootg.zunelauncher.music.Place

/**
 * A video in the look of an album row; see [PictureRow]. With [onPlay] the picture carries the
 * small play button and what the video is about runs under its text as a texture. [name] and
 * [cover] record where they sit, for its page's header to grow out of.
 */
@Composable
fun VideoRow(
    video: Video,
    modifier: Modifier,
    name: Place? = null,
    cover: Place? = null,
    onPlay: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    PictureRow(
        video.title,
        videoLine(video.line, video.durationMs, video.resumeMs),
        video.artwork,
        modifier,
        name,
        cover,
        texture = video.overview.takeIf { onPlay != null },
        onPlay = onPlay,
        onLongClick = onLongClick,
        onClick = onClick,
    )
}

/** A show or a season in the look of an album row; [name] and [cover] record where they sit, for the next page's header to grow out of. */
@Composable
fun SeriesRow(series: Series, name: Place, cover: Place, modifier: Modifier = Modifier, onClick: () -> Unit) {
    PictureRow(series.title, series.line, series.artwork, modifier, name, cover, onClick = onClick)
}
