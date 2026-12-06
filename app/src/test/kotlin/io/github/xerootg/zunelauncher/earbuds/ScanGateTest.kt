package io.github.xerootg.zunelauncher.earbuds

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The clock here only moves when a test moves it, and no timer ever fires: what a phone asleep
 * does to a timer on the main thread. Every scan must still end by the stamps alone.
 */
class ScanGateTest {
    private var now = 1_000_000L
    private val gate = ScanGate()

    private fun decide(connected: Boolean, watching: Boolean = false, resumeUntilMs: Long? = null) =
        gate.decide(granted = true, bluetoothOn = true, connected = connected, watching = watching, resumeUntilMs = resumeUntilMs, nowMs = now)

    // What the launcher does on a broadcast heard: decide again only when a limit has passed.
    private fun heard(connected: Boolean, watching: Boolean = false, resumeUntilMs: Long? = null): Boolean? =
        if (gate.overdue(now)) decide(connected, watching, resumeUntilMs).listen else null

    @Test
    fun leavingTheFrontWithTheScreenOffWhileLingeringEndsTheScanAtOnce() {
        gate.setInFront(true, interactive = true, nowMs = now)
        assertTrue(decide(connected = true).listen)
        // The buds go in the case: the set disconnects and still counts for a minute.
        now += 1_000
        val lingering = decide(connected = false)
        assertTrue(lingering.listen)
        assertEquals(now + LingerMs, lingering.nextMs)
        // The phone is locked within the minute; the stop sees the screen already off.
        now += 10_000
        gate.setInFront(false, interactive = false, nowMs = now)
        assertFalse(decide(connected = false).listen)
    }

    @Test
    fun aHoldThatOutlivesItsTimerInSleepEndsOnTheNextBroadcast() {
        gate.setInFront(true, interactive = true, nowMs = now)
        decide(connected = true)
        now += 1_000
        decide(connected = false)
        // Left with the screen on: a hold and the linger both run.
        now += 10_000
        gate.setInFront(false, interactive = true, nowMs = now)
        val held = decide(connected = false)
        assertTrue(held.listen)
        assertEquals(now + HoldMs, held.nextMs)
        // The phone sleeps before either timer fires; long after, a broadcast wakes it.
        now += 30 * 60_000
        assertEquals(false, heard(connected = false))
    }

    @Test
    fun theScreenGoingOffEndsAHold() {
        gate.setInFront(true, interactive = true, nowMs = now)
        decide(connected = true)
        gate.setInFront(false, interactive = true, nowMs = now)
        assertTrue(decide(connected = true).listen)
        gate.screenOff()
        assertFalse(decide(connected = true).listen)
    }

    @Test
    fun theLingerAloneEndsOnTheNextBroadcastAfterSleep() {
        gate.setInFront(true, interactive = true, nowMs = now)
        decide(connected = true)
        now += 1_000
        decide(connected = false)
        // Still in front, but the phone slept through the end of the minute.
        now += LingerMs + 5_000
        assertTrue(gate.overdue(now))
        val after = decide(connected = false)
        assertFalse(after.counted)
        assertFalse(after.listen)
        assertNull(after.nextMs)
    }

    @Test
    fun anOverdueResumeEndsTheScanOnTheNextBroadcast() {
        // Out of front, nothing playing (the rule paused it), the set still connected.
        val until = now + ResumeMs
        val waiting = decide(connected = true, resumeUntilMs = until)
        assertTrue(waiting.listen)
        assertTrue(waiting.pending)
        assertEquals(until, waiting.nextMs)
        // The phone sleeps; the next broadcast comes long after the five minutes.
        now += ResumeMs + 60_000
        assertEquals(false, heard(connected = true, resumeUntilMs = until))
    }

    @Test
    fun nothingIsDecidedAgainBeforeALimit() {
        gate.setInFront(true, interactive = true, nowMs = now)
        decide(connected = true)
        now += 1_000
        decide(connected = false)
        now += 1_000
        assertNull(heard(connected = false))
    }

    @Test
    fun ownPlaybackKeepsListeningWithTheScreenOff() {
        gate.setInFront(true, interactive = true, nowMs = now)
        decide(connected = true, watching = true)
        gate.setInFront(false, interactive = false, nowMs = now)
        assertTrue(decide(connected = true, watching = true).listen)
    }

    @Test
    fun aResumeIsNotPendingOnceTheSetIsGone() {
        val until = now + ResumeMs
        decide(connected = true, resumeUntilMs = until)
        val gone = decide(connected = false, resumeUntilMs = until)
        assertFalse(gone.pending)
        assertFalse(gone.listen)
    }

    @Test
    fun thePausedResumeFromTheRuleEndsByItsStamp() {
        // The rule's own pending resume, fed through the gate as the launcher does.
        val pause = EarPause()
        val both = setOf(Part.Left, Part.Right)
        val left = setOf(Part.Left)
        pause.onPlaying(true)
        listOf(both, both, left).forEach { pause.onWorn(it, playing = true, enabled = true, attached = true, nowMs = now) }
        assertEquals(EarAction.Pause, pause.onWorn(left, playing = true, enabled = true, attached = true, nowMs = now))
        pause.onPlaying(false)
        assertTrue(decide(connected = true, resumeUntilMs = pause.resumeUntilMs()).listen)
        now += ResumeMs
        assertEquals(false, heard(connected = true, resumeUntilMs = pause.resumeUntilMs()))
    }

    @Test
    fun aConnectedSetWithTheLauncherOnShowIsListenedFor() {
        // Until told the launcher is on show, a connected set alone is no reason to listen.
        val before = decide(connected = true)
        assertFalse(before.front)
        assertFalse(before.listen)
        gate.setInFront(true, interactive = true, nowMs = now)
        val shown = decide(connected = true)
        assertTrue(shown.front)
        assertTrue(shown.listen)
        // Within the hold after leaving it still counts as in front.
        gate.setInFront(false, interactive = true, nowMs = now)
        assertTrue(decide(connected = true).front)
    }
}
