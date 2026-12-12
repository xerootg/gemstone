package io.github.xerootg.gemstone.motion

import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.util.lerp

/** How far a flipping page is turned about its upright axis, in degrees, and how opaque it is. */
data class Turn(val degrees: Float, val alpha: Float)

/**
 * The page flip, for screens that turn over like a card instead of moving in depth. The
 * leaving page turns edge-on in 20 frames at a steady speed and is gone; the arriving page
 * waits 15 frames, then turns flat from edge-on while brightening from 0.4, over 25 frames
 * with a firm settle. Both turn the same way within one flip, so the second page reads as
 * the back of the first.
 */
object PageFlip {
    const val Frames = 40
    private const val LeaveFrames = 20f
    private const val ArriveDelay = 15f
    private const val ArriveFrames = 25f
    private const val EdgeOn = 89f

    /** The leaving page at [progress] 0..1 through the whole flip. */
    fun leaving(progress: Float): Turn {
        val t = progress * Frames / LeaveFrames
        return if (t >= 1f) Turn(EdgeOn, 0f) else Turn(EdgeOn * t.coerceAtLeast(0f), 1f)
    }

    /** The arriving page at [progress] 0..1 through the whole flip. */
    fun arriving(progress: Float): Turn {
        val t = (progress * Frames - ArriveDelay) / ArriveFrames
        if (t <= 0f) return Turn(-EdgeOn, 0f)
        val e = Settle.Firm.transform(t)
        return Turn(EdgeOn * (e - 1f), lerp(0.4f, 1f, e))
    }
}

/**
 * Turns a whole page during a flip. Going forward pages turn one way and going back the
 * other, so returning undoes the turn that brought the page in.
 */
internal fun Modifier.flipping(progress: () -> Float, leaving: Boolean, forward: Boolean): Modifier = graphicsLayer {
    val turn = if (leaving) PageFlip.leaving(progress()) else PageFlip.arriving(progress())
    rotationY = if (forward) turn.degrees else -turn.degrees
    alpha = turn.alpha
    // Seen from the same distance as everything else, so a turning page swells toward the
    // viewer no more than the turned screen or a part rushing out of depth does. The page fills
    // the screen, so its own width is the screen's.
    cameraDistance = Perspective.cameraDistance(size.width)
}
