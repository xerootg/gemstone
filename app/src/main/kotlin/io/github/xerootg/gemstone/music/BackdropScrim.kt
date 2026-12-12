package io.github.xerootg.gemstone.music

import android.graphics.Bitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.core.graphics.scale
import kotlin.math.pow

/**
 * How strong the scrim over an artist's picture is. At rest it is light in the middle and heavy
 * toward the corners, so the picture reads as a texture; over a picture with bright parts on a
 * dark page (or dark parts on a light one) the middle is deepened until those parts, seen through
 * it, are no closer to the text's colour than a fifth of the way from the page's own. There even
 * half-bright text, as the up-next lines are, keeps about 4.5:1 against the picture, and full
 * text well over that.
 */
object BackdropScrim {
    /** The middle of the scrim over a picture whose [tones] were measured, on a dark page or a light one. */
    fun middleFor(tones: Tones, dark: Boolean): Float =
        if (dark) deepened(tones.brightest, DARK_MIDDLE, DARK_CORNERS) else deepened(1f - tones.darkest, LIGHT_MIDDLE, LIGHT_CORNERS)

    // How far a scrim of the page's colour must go so that a part of the picture [away] from
    // that colour (0 the page's own, 1 the text's) ends up within [REACH] of it; never past the
    // corners, which are already that deep or near it.
    private fun deepened(away: Float, rest: Float, most: Float): Float =
        if (away <= 0f) rest else (1f - REACH / away).coerceIn(rest, most)

    private const val REACH = 0.2f
    const val DARK_MIDDLE = 0.4f
    const val DARK_CORNERS = 0.8f
    const val LIGHT_MIDDLE = 0.6f
    const val LIGHT_CORNERS = 0.85f
}

/**
 * The tone of a picture's darkest and brightest tenth, each 0 black to 1 white on the screen's
 * own scale, where a scrim's opacity scales them directly. A tenth rather than the extremes, so
 * a few stray pixels do not darken the whole backdrop; a tenth rather than the mean, so a bright
 * sky over a dark scene still counts.
 */
class Tones(val darkest: Float, val brightest: Float) {
    companion object {
        /** Measured from [pixels] as packed ARGB. */
        fun of(pixels: IntArray): Tones {
            if (pixels.isEmpty()) return Tones(0f, 0f)
            val tones = FloatArray(pixels.size) { tone(pixels[it]) }.apply { sort() }
            val tenth = (tones.size / 10).coerceAtMost(tones.size - 1)
            return Tones(tones[tenth], tones[tones.size - 1 - tenth])
        }

        /**
         * Measured from [image], shrunk first, as only the spread of tones matters; off the main
         * thread. A picture held only by the graphics hardware cannot have its pixels read, so it
         * is copied into memory first.
         */
        fun of(image: ImageBitmap): Tones {
            val source = image.asAndroidBitmap()
            val bitmap = if (source.config == Bitmap.Config.HARDWARE) source.copy(Bitmap.Config.ARGB_8888, false) else source
            val small = bitmap.scale(SAMPLE, SAMPLE)
            // The copy is freed at once rather than left for the collector; scaling hands back
            // the same bitmap when it is already the sample's size, which is still needed.
            if (bitmap !== source && bitmap !== small) bitmap.recycle()
            val pixels = IntArray(SAMPLE * SAMPLE)
            small.getPixels(pixels, 0, SAMPLE, 0, 0, SAMPLE, SAMPLE)
            return of(pixels)
        }

        // The pixel's luminance, encoded back to the screen's scale.
        private fun tone(argb: Int): Float {
            val y = 0.2126f * linear(argb shr 16) + 0.7152f * linear(argb shr 8) + 0.0722f * linear(argb)
            return if (y <= 0.0031308f) 12.92f * y else 1.055f * y.pow(1f / 2.4f) - 0.055f
        }

        private fun linear(channel: Int): Float {
            val c = (channel and 0xFF) / 255f
            return if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)
        }

        private const val SAMPLE = 32
    }
}
