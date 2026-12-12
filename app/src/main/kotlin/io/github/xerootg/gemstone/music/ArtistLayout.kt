package io.github.xerootg.gemstone.music

import io.github.xerootg.gemstone.ui.TypeRule
import io.github.xerootg.gemstone.ui.GemType
import io.github.xerootg.gemstone.ui.ListLead
import kotlin.math.roundToInt

/**
 * Where the artist page's parts stand, as plain numbers so they can be checked without a screen.
 * Units are the canvas's, counted from under the gap every list opens with at the top of a
 * section's scrolling area ([ListLead]).
 */
object ArtistLayout {
    /**
     * How far the pictures and related artists start down their section: as far as the first
     * album row does under the toolbar and its heading, so every section's content starts on one
     * line. The line naming the catalogue they came from stands where that heading would.
     */
    const val LeadIn = 94f

    /** Where the catalogue's line hangs in the lead-in, as a list heading does under a toolbar. */
    const val LeadInLine = 72f

    /** Where a stand-in line hangs in a section with a lead-in: the heading's place less its own 16. */
    const val LeadInStandIn = LeadInLine - 16f

    /** How far under the artist's name in about a stand-in line starts: the gap a list leaves above its first row. */
    const val NameStandIn = 16f

    /** The artist's name in about: where its first line's box starts, the block one line takes, and each further line. */
    const val NameTop = 32f
    const val NameBlock = 58f
    val NamePitch = GemType.Huge.lineHeight.value * TypeRule.UnitsPerSp

    /** The height, from the top of the section, of the artist's name set in [lines] lines. */
    fun nameHeight(lines: Int): Float = NameTop + NameBlock + NamePitch * (lines.coerceAtLeast(1) - 1)

    /** How many lines a text takes whose first and last baselines are [first] and [last] apart by lines [pitch] apart. */
    fun linesSpanned(first: Float, last: Float, pitch: Float): Int =
        if (pitch <= 0f) 1 else 1 + ((last - first) / pitch).roundToInt().coerceAtLeast(0)

    /**
     * The vertical bias that keeps the band of a square picture [square] across, drawn [above]
     * units above the top of a box [box] tall, as cropping to fill does: -1 keeps the top, 0 the
     * middle and 1 the foot. Pictures of people keep their faces nearer the top than the middle.
     */
    fun cropBias(square: Float, above: Float, box: Float): Float =
        if (square <= box) 0f else (2f * above / (square - box) - 1f).coerceIn(-1f, 1f)

    /** A picture tile's crop: a 140-unit square 4 above its 96-unit picture. */
    val PictureBias = cropBias(140f, 4f, 96f)

    /** A related artist's crop: a 258-unit square 20 above its 128-unit picture. */
    val RelatedBias = cropBias(258f, 20f, 128f)
}
