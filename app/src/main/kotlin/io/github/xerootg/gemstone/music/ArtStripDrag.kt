package io.github.xerootg.gemstone.music

import io.github.xerootg.gemstone.motion.GemRelease
import io.github.xerootg.gemstone.motion.RubberBand
import kotlin.math.abs

// How the now-playing cover answers a finger. Places and travel are shares of the strip's width,
// negative toward the next song (the finger moving left) and positive toward the previous one,
// as the strip itself is drawn.

/** How far the cover must be dragged, as a share of the width, before letting go skips. */
const val SkipDrag = 0.25f

/** With no song beyond, the furthest the cover gives way under the finger. */
const val StripGive = 1f / 6f

/**
 * Which way letting go with the cover at [at], the finger moving at [velocity] (pixels a second,
 * negative leftward), skips: 1 to the next song, -1 to the previous, 0 for none. A flick past
 * [fling] skips its way however short the drag; a flick back against a drag calls it off.
 */
fun stripRelease(at: Float, velocity: Float, fling: Float): Int =
    GemRelease.target(-at, -velocity, fling, reach = SkipDrag).coerceIn(-1, 1)

/**
 * Where the cover is drawn when the finger has carried it [travel]: one for one toward a song
 * that is there, and where there is none, giving way ever more stiffly, never past [StripGive].
 */
fun stripDrag(travel: Float, hasNext: Boolean, hasPrevious: Boolean): Float =
    if (if (travel < 0f) hasNext else hasPrevious) travel.coerceIn(-1f, 1f) else RubberBand.offset(travel, StripGive)

/**
 * Whether a cover caught at [shown] stands further out than giving way could ever draw it, as a
 * song still arriving can. Such a drag moves the cover one for one, as toward a song, so it
 * neither jumps on the touch nor sticks; let go, it settles back as usual.
 */
fun caughtBeyondGive(shown: Float): Boolean = abs(shown) >= StripGive

/** The finger travel that draws the cover at [shown]: the inverse of [stripDrag], for a drag caught mid-move. */
fun stripTravel(shown: Float, hasNext: Boolean, hasPrevious: Boolean): Float =
    if (if (shown < 0f) hasNext else hasPrevious) shown else RubberBand.pull(shown, StripGive)
