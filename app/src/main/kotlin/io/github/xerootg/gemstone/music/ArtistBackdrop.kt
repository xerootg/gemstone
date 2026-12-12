package io.github.xerootg.gemstone.music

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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.util.lerp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.media.Playable
import io.github.xerootg.gemstone.media.Track
import io.github.xerootg.gemstone.motion.GemMotion
import io.github.xerootg.gemstone.ui.LocalPalette
import io.github.xerootg.gemstone.ui.gemUnits
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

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
 * background colour, lighter in the middle and heavier toward the edges: dark over the
 * picture on a dark page and light on a light one, so the page's text keeps its contrast. The
 * scrim is an ellipse fitted to the picture: it reaches its heaviest at the picture's edges, so
 * the screen's top and bottom edges, which nearly meet the picture's, are dimmed more than its
 * sides, inside the picture's overhang, and the corners lie under the heaviest part. A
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
        val height = maxHeight + gemUnits(4f)
        val px = with(LocalDensity.current) { maxOf(width, height).roundToPx() }
        val lifecycle = LocalLifecycleOwner.current.lifecycle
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
                image = retried(lifecycle.currentStateFlow.map { it.isAtLeast(Lifecycle.State.STARTED) }) { loader.load(picture, px) }
            }
            val shown = image
            val layer = Layer(picture, px, generation, shown, withContext(Dispatchers.Default) { Tones.of(shown) })
            layers += layer
            layer.alpha.animateTo(1f, fade())
            delay(GemMotion.frames(DropFrames - FadeFrames).toLong())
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
                // A circle as tall as the picture, squeezed to its width: an ellipse touching the
                // picture's edges. Past it, in the picture's corners, the scrim holds at its heaviest.
                val squeeze = if (size.height > 0f) size.width / size.height else 1f
                val radius = (size.height / 2f).coerceAtLeast(1f)
                scale(squeeze, 1f, pivot = center) {
                    drawRect(
                        Brush.radialGradient(
                            ScrimFrom to palette.background.copy(alpha = middle),
                            ScrimTo to palette.background.copy(alpha = corners),
                            center = center,
                            radius = radius,
                        ),
                        topLeft = Offset(center.x - size.width / (2f * squeeze), 0f),
                        size = Size(size.width / squeeze, size.height),
                    )
                }
            }
        }
    }
}

// Where along the ellipse's radius the scrim starts to deepen from its middle, and where it is at
// its heaviest: just out from the centre, and just in from the picture's edge.
private const val ScrimFrom = 0.03f
private const val ScrimTo = 0.98f

private fun fade() = tween<Float>(GemMotion.frames(FadeFrames), easing = LinearEasing)

private const val RetryMs = 30_000L

/**
 * A picture that failed to load is tried again every half minute for as long as it is wanted on
 * screen, so a while without a network does not leave now playing bare for the rest of the
 * artist's songs. Leaving the page or a new picture ends the tries. While the launcher is not
 * on show ([started] false: another app in front, or the screen off) no try is made; the next
 * waits for it to come back and is made then. One the source has none of is remembered as
 * missing by the loader, so trying it again asks nothing.
 */
internal suspend fun <T : Any> retried(started: Flow<Boolean>, intervalMs: Long = RetryMs, load: suspend () -> T?): T {
    while (true) {
        delay(intervalMs)
        started.first { it }
        load()?.let { return it }
    }
}

/**
 * The picture of the artist of [item], a song: the first its source has, or, when the source has
 * none and a catalogue that looks artists up is switched on, the first the catalogue has of the
 * artist of that name. The catalogue is asked only while now playing is on screen, and what it
 * said is kept for the session, so each artist is asked about once. Null for anything that is not
 * a song, and when nobody has one. A new answer replaces the old without passing through null, so
 * a backdrop does not blink out while the next song's artist is asked for.
 */
@Composable
fun rememberArtistPicture(app: GemApp, item: Playable?): String? {
    val market by app.market.collectAsState()
    val providers = remember(market) { market.filter { it.artistLookup != null } }
    val id = item?.id
    val name = (item as? Track)?.artist
    return rememberMedia(app.library, id, name, providers) {
        id?.takeIf { knowsArtists(it) }?.let { artistInfo(it) }?.pictures?.firstOrNull()
            ?: name?.let { app.artistLookups.find(providers, it) }?.firstNotNullOfOrNull { it.details?.pictures?.firstOrNull()?.largest }
    }
}
