package io.github.xerootg.gemstone

import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.compose.runtime.snapshots.Snapshot
import org.robolectric.Shadows.shadowOf
import java.time.Duration

/**
 * One finger on a screen composed in a Robolectric test, touching it as a person would: down,
 * moves a frame apart, and up, each a real touch event sent to [view] (the window's own view, so
 * positions are in window pixels). The clock moves on with each event and the main thread runs
 * what it queued, so a drag's coroutine keeps up and the speed a gesture is let go at is the one
 * its events were spaced at.
 */
class TestFinger(private val view: View) {
    private var down = 0L
    private var now = 0L
    private var x = 0f
    private var y = 0f

    // The last move's step and how long it took, which a lift carries on with, as a finger let
    // go while moving does.
    private var step = 0f
    private var lastWait = Frame

    fun down(atX: Float, atY: Float) {
        x = atX
        y = atY
        step = 0f
        lastWait = Frame
        now = SystemClock.uptimeMillis()
        down = now
        send(MotionEvent.ACTION_DOWN)
    }

    /**
     * Moves [dx] pixels sideways in [frames] even steps over [millis], a frame each unless said
     * otherwise, so the finger travels at dx / millis. The steps' times are rounded to whole
     * milliseconds as they add up, so the whole move takes [millis] exactly.
     */
    fun moveBy(dx: Float, frames: Int = 1, millis: Long = frames * Frame) {
        step = dx / frames
        var spent = 0L
        for (frame in 1..frames) {
            val at = millis * frame / frames
            lastWait = at - spent
            spent = at
            pass(lastWait)
            x += step
            send(MotionEvent.ACTION_MOVE)
        }
    }

    /** Holds the finger still for [millis], long enough for a gesture's speed to come down to nothing. */
    fun hold(millis: Long) {
        step = 0f
        lastWait = Frame
        var left = millis
        while (left > 0) {
            val wait = minOf(left, Frame)
            pass(wait)
            left -= wait
            send(MotionEvent.ACTION_MOVE)
        }
    }

    /** Lifts the finger as long after the last event as that one took, still moving as it last moved. */
    fun up() {
        pass(lastWait)
        x += step
        send(MotionEvent.ACTION_UP)
    }

    /** A press and a lift at one place, a moment apart. */
    fun tap(atX: Float, atY: Float) {
        down(atX, atY)
        pass(50)
        send(MotionEvent.ACTION_UP)
    }

    // The events keep their own time, a frame apart, rather than reading the clock after the
    // main thread has run: what that runs can move the clock on further, and a gesture whose
    // events land unevenly late reads as a finger that stopped.
    private fun pass(millis: Long) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis))
        now += millis
    }

    private fun send(action: Int) {
        val event = MotionEvent.obtain(down, now, action, x, y, 0)
        view.dispatchTouchEvent(event)
        event.recycle()
        Snapshot.sendApplyNotifications()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private companion object {
        const val Frame = 16L
    }
}
