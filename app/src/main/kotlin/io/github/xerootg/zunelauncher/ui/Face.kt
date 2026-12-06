package io.github.xerootg.zunelauncher.ui

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import kotlin.math.abs

/**
 * The five faces the type ramp draws with, lightest first, by the weight [ZuneType] asks for
 * each. The black weight has no face of its own: it is the bold one drawn heavier.
 */
enum class FaceSlot(val label: String, val weight: FontWeight) {
    Light("light", FontWeight.Light),
    SemiLight("semilight", FontWeight.Normal),
    Regular("regular", FontWeight.Medium),
    SemiBold("semibold", FontWeight.SemiBold),
    Bold("bold", FontWeight.Bold),
    ;

    companion object {
        /** The slot that draws [weight]; black is drawn from bold, and an unknown weight from the light face. */
        fun of(weight: FontWeight?): FaceSlot = when (weight) {
            FontWeight.Black -> Bold
            else -> entries.firstOrNull { it.weight == weight } ?: Light
        }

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
 * laid out (see [inFace]), and [ascents] (ems, by slot) say how far below the top of its box
 * each face puts its baseline. Every slot has an ascent.
 */
class ZuneFace(val family: FontFamily, private val ascents: Map<FaceSlot, Float>) {
    fun ascent(weight: FontWeight?): Float = ascents.getValue(FaceSlot.of(weight))

    companion object {
        /**
         * The bundled face's ascent, its Windows ascent of 2210 over 2048 units per em, as its
         * files state (a test reads them to keep this true).
         */
        const val BuiltInAscent = 2210f / 2048f

        val BuiltIn = ZuneFace(Selawik, FaceSlot.entries.associateWith { BuiltInAscent })
    }
}

/** The faces in use; the root provides the owner's when they have chosen their own. */
val LocalZuneFace = staticCompositionLocalOf { ZuneFace.BuiltIn }
