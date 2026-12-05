package io.github.xerootg.zunelauncher.ui

/**
 * How long a confirming hold must last, in milliseconds of real time. It is kept on the clock,
 * not in an animation, because animations follow the system's animation speed: with animations
 * turned off one would finish at once and make the hold a tap.
 */
const val HOLD_MILLIS = 1000L

/** How full the hold control is after [elapsedMillis] of holding, from 0 to 1. */
fun holdFill(elapsedMillis: Long): Float = (elapsedMillis.toFloat() / HOLD_MILLIS).coerceIn(0f, 1f)

/** Whether a hold of [elapsedMillis], with the finger still down, has lasted long enough to act. */
fun holdComplete(elapsedMillis: Long): Boolean = elapsedMillis >= HOLD_MILLIS
