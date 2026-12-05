package io.github.xerootg.zunelauncher.music

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.util.lerp
import io.github.xerootg.zunelauncher.media.Artwork
import io.github.xerootg.zunelauncher.media.MediaId
import io.github.xerootg.zunelauncher.media.MediaSource
import io.github.xerootg.zunelauncher.motion.ZuneMotion
import io.github.xerootg.zunelauncher.ui.LocalPalette
import io.github.xerootg.zunelauncher.ui.zuneUnits
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlin.math.hypot

/**
 * One picture in the backdrop, fading in over those before it, with the size it was loaded for
 * and the loader's [generation] then, so a resize or a rescan loads it afresh, and its [tones],
 * which set how deep the scrim over it must be.
 */
private class Layer(val picture: String, val px: Int, val generation: Int, val image: ImageBitmap, val tones: Tones) {
    val alpha = Animatable(0f)
}

// A new picture fades in over this many frames; the one under it goes only a little later,
// so nothing shows through while the fade finishes.
private const val FadeFrames = 23
private const val DropFrames = 33

/**
 * The artist's picture behind a whole page, dimmed so that it reads as a texture. It is a third
 * wider than the screen and a little taller, cropped to fill, under a scrim of the page's own
 * background colour, lighter in the middle and heavier toward the corners: dark over the
 * picture on a dark page and light on a light one, so the page's text keeps its contrast. A
 * light page's scrim is heavier, since dark text loses more against a photo than light text,
 * and a picture with parts near the text's colour gets a deeper middle (see [BackdropScrim]);
 * while one picture fades over another the scrim moves between theirs with it.
 *
 * A new picture fades in over the old, which stays put until it is covered; with [picture]
 * null whatever shows fades out, and with nothing ever shown nothing is drawn, so a page
 * without a picture looks as it would without the backdrop. The picture shows only once it
 * has loaded. [pictureAlpha] and [scrimAlpha] let a page fade the two apart as it arrives.
 */
@Composable
fun ArtistBackdrop(
    picture: String?,
    modifier: Modifier = Modifier,
    pictureAlpha: () -> Float = { 1f },
    scrimAlpha: () -> Float = { 1f },
) {
    val loader = LocalArtwork.current
    val palette = LocalPalette.current
    val layers = remember { mutableStateListOf<Layer>() }
    val generation by loader.generation.collectAsState()
    BoxWithConstraints(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val width = maxWidth * (360f / 272f)
        val height = maxHeight + zuneUnits(4f)
        val px = with(LocalDensity.current) { maxOf(width, height).roundToPx() }
        LaunchedEffect(picture, px, generation) {
            val top = layers.lastOrNull()
            if (top != null && picture == top.picture && px == top.px && generation == top.generation) {
                // Back to the picture already on top, perhaps halfway through fading out.
                top.alpha.animateTo(1f, fade())
                layers.removeAll { it !== top }
                return@LaunchedEffect
            }
            var image = picture?.let { loader.cached(it, px) ?: loader.load(it, px) }
            if (picture == null || image == null) {
                // Nothing to show: fade out whatever is there.
                coroutineScope { layers.toList().map { async { it.alpha.animateTo(0f, fade()) } }.awaitAll() }
                layers.clear()
                if (picture == null) return@LaunchedEffect
                image = retried(loader, picture, px) ?: return@LaunchedEffect
            }
            val shown = image
            val layer = Layer(picture, px, generation, shown, withContext(Dispatchers.Default) { Tones.of(shown) })
            layers += layer
            layer.alpha.animateTo(1f, fade())
            delay(ZuneMotion.frames(DropFrames - FadeFrames).toLong())
            layers.removeAll { it !== layer }
        }
        if (layers.isEmpty()) return@BoxWithConstraints
        Box(Modifier.requiredSize(width, height)) {
            for (layer in layers) {
                Image(
                    layer.image,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize().graphicsLayer { alpha = layer.alpha.value * pictureAlpha() },
                    contentScale = ContentScale.Crop,
                )
            }
            Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = scrimAlpha() }) {
                // Each picture's scrim, weighed as the pictures are shown over each other.
                var middle = if (palette.isDark) BackdropScrim.DARK_MIDDLE else BackdropScrim.LIGHT_MIDDLE
                for (layer in layers) middle = lerp(middle, BackdropScrim.middleFor(layer.tones, palette.isDark), layer.alpha.value)
                val corners = if (palette.isDark) BackdropScrim.DARK_CORNERS else BackdropScrim.LIGHT_CORNERS
                drawRect(
                    Brush.radialGradient(
                        listOf(palette.background.copy(alpha = middle), palette.background.copy(alpha = corners)),
                        center = center,
                        radius = (hypot(size.width, size.height) / 2f).coerceAtLeast(1f),
                    ),
                )
            }
        }
    }
}

private fun fade() = tween<Float>(ZuneMotion.frames(FadeFrames), easing = LinearEasing)

private const val RetryMs = 30_000L
private const val Retries = 3

// A picture that failed to load is tried again a few times, so a moment without a network does
// not leave now playing bare for the rest of the artist's songs. One the source has none of is
// remembered as missing by the loader, so trying it again asks nothing.
private suspend fun retried(loader: Artwork, picture: String, px: Int): ImageBitmap? {
    repeat(Retries) {
        delay(RetryMs)
        loader.load(picture, px)?.let { return it }
    }
    return null
}

/**
 * The first picture the source of [id] has of its artist ([id] an artist, or a track for its
 * artist), or null when it has none or keeps no such thing. A new answer replaces the old
 * without passing through null, so a backdrop does not blink out while the next song's artist
 * is asked for.
 */
@Composable
fun rememberArtistPicture(source: MediaSource, id: MediaId?): String? =
    rememberMedia(source, id) { id?.takeIf { knowsArtists(it) }?.let { artistInfo(it) }?.pictures?.firstOrNull() }
