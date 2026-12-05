package io.github.xerootg.zunelauncher.videos

import io.github.xerootg.zunelauncher.media.PlayState
import io.github.xerootg.zunelauncher.music.formatTime

// The small decisions behind the video screens, kept free of Android so they can be tested.

/** How long the player's controls stay up while a video plays and nothing touches them. */
const val ControlsHideMs = 3_000L

/** A video row's second line: how long it runs, or nothing when the source does not know. */
fun lengthLine(durationMs: Long): String = if (durationMs > 0) formatTime(durationMs) else ""

/**
 * Whether the controls go away by themselves. Only while a video is heard and the line is not
 * being dragged: paused, ended or still starting, the owner is likely about to use them.
 */
fun controlsHideThemselves(state: PlayState, scrubbing: Boolean): Boolean = state == PlayState.Playing && !scrubbing

/** Whether the big button shows pause: whenever the owner means the video to play, even while it loads. */
fun showsPause(state: PlayState): Boolean = state == PlayState.Playing || state == PlayState.Buffering
