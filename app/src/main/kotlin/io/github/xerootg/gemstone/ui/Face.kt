package io.github.xerootg.gemstone.ui

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import kotlin.math.abs

/**
 * The six faces the type ramp draws with, lightest first, by the weight [GemType] asks for
 * each. The bundled typeface has no black face, so [GemFace.hasBlack] is false for it and
 * [TypeText] draws bold heavier instead; supplying a black face draws it directly.
 */
enum class FaceSlot(val label: String, val weight: FontWeight) {
    Light("light", FontWeight.Light),
    SemiLight("semilight", FontWeight.Normal),
    Regular("regular", FontWeight.Medium),
    SemiBold("semibold", FontWeight.SemiBold),
    Bold("bold", FontWeight.Bold),
    Black("black", FontWeight.Black),
    ;

    companion object {
        /** The slot that draws [weight]; an unknown weight falls back to the light face. */
        fun of(weight: FontWeight?): FaceSlot = entries.firstOrNull { it.weight == weight } ?: Light

        /**
         * The supplied slot that stands in for [slot]: itself if supplied, else the nearest
         * supplied one, the lighter of two equally near, as the ramp leans light; null when
         * nothing is supplied.
         */
        fun nearest(slot: FaceSlot, supplied: Set<FaceSlot>): FaceSlot? =
            supplied.minWithOrNull(compareBy<FaceSlot> { abs(it.ordinal - slot.ordinal) }.thenBy { it.ordinal })
    }
}

/**
 * The faces the launcher draws with: [family] stands in for the ramp's family wherever text is
 * laid out (see [inFace]), [ascents] (ems, by slot) say how far below the top of its box
 * each face puts its baseline, and [hasBlack] says whether [FontWeight.Black] has its own face
 * instead of needing bold stroked heavier. Every slot has an ascent.
 */
class GemFace(val family: FontFamily, private val ascents: Map<FaceSlot, Float>, val hasBlack: Boolean = false) {
    fun ascent(weight: FontWeight?): Float = ascents.getValue(FaceSlot.of(weight))

    companion object {
        /**
         * The bundled face's ascent, its Windows ascent of 2210 over 2048 units per em, as its
         * files state (a test reads them to keep this true).
         */
        const val BuiltInAscent = 2210f / 2048f

        val BuiltIn = GemFace(Selawik, FaceSlot.entries.associateWith { BuiltInAscent }, hasBlack = false)
    }
}

/** The faces in use; the root provides the owner's when they have chosen their own. */
val LocalGemFace = staticCompositionLocalOf { GemFace.BuiltIn }
