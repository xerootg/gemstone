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
