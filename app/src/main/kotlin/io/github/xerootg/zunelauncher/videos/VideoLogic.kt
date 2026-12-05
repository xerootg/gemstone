package io.github.xerootg.zunelauncher.videos

import io.github.xerootg.zunelauncher.media.PlayState
import io.github.xerootg.zunelauncher.music.formatTime
import kotlin.math.abs

// The small decisions behind the video screens, kept free of Android so they can be tested.

/** How long the player's controls stay up while a video plays and nothing touches them. */
const val ControlsHideMs = 3_000L

/** How long the scrub mark waits at a let-go place for the player to report it got there. */
const val SeekLandingTimeoutMs = 1_000L

/**
 * Whether the player has reported a position where a seek was aimed. Positions come a few
 * times a second, and a playing video has moved on a little by the time one arrives, so near
 * is enough; a tick from the old place, sent before the seek landed, is not near.
 */
fun seekLanded(positionMs: Long, targetMs: Long): Boolean = abs(positionMs - targetMs) <= SeekLandedWithinMs

private const val SeekLandedWithinMs = 500L

/** How long a video runs, or nothing when the source does not know. */
fun lengthLine(durationMs: Long): String = if (durationMs > 0) formatTime(durationMs) else ""

/**
 * A video row's second line: its own detail (a film's year, an episode's number) and how long
 * it runs, or, once partly watched, where it was left of how long: "2004 · 42:10 of 1:52:03".
 */
fun videoLine(line: String, durationMs: Long, resumeMs: Long): String {
    val length = when {
        resumeMs > 0 && durationMs > 0 -> "${formatTime(resumeMs)} of ${formatTime(durationMs)}"
        resumeMs > 0 -> "from ${formatTime(resumeMs)}"
        else -> lengthLine(durationMs)
    }
    return listOf(line, length).filter { it.isNotEmpty() }.joinToString(" · ")
}

/**
 * Whether the controls go away by themselves. Only while a video is heard and no finger is on
 * the screen: paused, ended or still starting, the owner is likely about to use them, and a
 * button or the line being held must not vanish from under the finger.
 */
fun controlsHideThemselves(state: PlayState, held: Boolean): Boolean = state == PlayState.Playing && !held

/**
 * Whether the controls come back by themselves: when the video stops being heard for a reason
 * the owner may not have seen, such as reaching its end or a headset pausing it. Not while the
 * player is leaving, which pauses the video itself and is already out of the owner's way.
 */
fun controlsShowThemselves(state: PlayState, departing: Boolean): Boolean =
    !departing && (state == PlayState.Paused || state == PlayState.Ended)

/** Whether the screen stays on: while a video plays, and while it waits for data to go on playing. */
fun keepsScreenOn(state: PlayState): Boolean = state == PlayState.Playing || state == PlayState.Buffering

/**
 * How much a picture fitted to the screen must grow to fill it instead, cropping the overhang:
 * the ratio of the two shapes, whichever way round is larger. [screen] and [video] are width over
 * height; one not known yet leaves the picture as it is.
 */
fun fillScale(screen: Float, video: Float): Float =
    if (screen <= 0f || video <= 0f) 1f else maxOf(screen / video, video / screen)

/**
 * Where the video controls stand on their canvas, in units: its size, the title's slot, the top
 * left of previous, play and next and of the line along the bottom with its length, and the zoom
 * button. The back button always takes the canvas's top left corner.
 */
data class ControlsPlaces(
    val width: Float,
    val height: Float,
    val titleLeft: Float,
    val titleTop: Float,
    val titleWidth: Float,
    val previousLeft: Float,
    val playLeft: Float,
    val nextLeft: Float,
    val skipTop: Float,
    val playTop: Float,
    val scrubLeft: Float,
    val scrubTop: Float,
    val scrubWidth: Float,
    val zoomLeft: Float,
    val zoomTop: Float,
)

// The turned canvas is 480 by 272; a wider phone's extra width goes between the parts at the
// sides, and the line along the bottom stretches to keep 58 units from each side.
private const val TurnedWidth = 480f
private const val TurnedHeight = 272f
private const val ScrubInset = 58f
private const val ZoomCell = 48f
private const val ZoomInset = 8f

/** The controls on a turned phone, with [spareWidth] units of width beyond 480. */
fun turnedControls(spareWidth: Float): ControlsPlaces {
    val width = TurnedWidth + spareWidth.coerceAtLeast(0f)
    val middle = width / 2f
    return ControlsPlaces(
        width = width,
        height = TurnedHeight,
        titleLeft = 96f,
        titleTop = 22f,
        titleWidth = width - 96f - ZoomCell - 2 * ZoomInset,
        previousLeft = middle - 156f,
        playLeft = middle - 76f,
        nextLeft = middle + 76f,
        skipTop = 76f,
        playTop = 104f,
        scrubLeft = ScrubInset,
        scrubTop = 204f,
        scrubWidth = width - 2 * ScrubInset,
        zoomLeft = width - ZoomCell - ZoomInset,
        zoomTop = ZoomInset,
    )
}

// On an upright phone the controls keep their full size on a canvas 272 wide: the title under the
// back button, the three buttons across the middle in narrower cells, and the line along the foot.
private const val UprightWidth = 272f
private const val UprightHeight = 480f
private const val UprightInset = 8f
private const val UprightSkip = 60f
private const val ScrubRoom = 68f

/** The controls on an upright phone, with [spareHeight] units of height beyond 480. */
fun uprightControls(spareHeight: Float): ControlsPlaces {
    val height = UprightHeight + spareHeight.coerceAtLeast(0f)
    val middle = height / 2f
    return ControlsPlaces(
        width = UprightWidth,
        height = height,
        titleLeft = 16f,
        titleTop = 96f,
        titleWidth = UprightWidth - 16f - UprightInset,
        previousLeft = 0f,
        playLeft = UprightSkip,
        nextLeft = UprightWidth - UprightSkip,
        skipTop = middle - 60f,
        playTop = middle - 32f,
        scrubLeft = UprightInset,
        scrubTop = height - ScrubRoom - UprightInset,
        scrubWidth = UprightWidth - 2 * UprightInset,
        zoomLeft = UprightWidth - ZoomCell - ZoomInset,
        zoomTop = ZoomInset,
    )
}
