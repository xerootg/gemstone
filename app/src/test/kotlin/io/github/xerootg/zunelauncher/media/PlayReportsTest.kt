package io.github.xerootg.zunelauncher.media

import io.github.xerootg.zunelauncher.media.PlayReport.Stage
import org.junit.Assert.assertEquals
import org.junit.Test

class PlayReportsTest {
    private val sent = ArrayList<Pair<String, PlayReport>>()
    private val reports = PlayReports { id, report -> sent += id.key to report }
    private val a = MediaId("s", MediaId.Kind.Video, "a")
    private val b = MediaId("s", MediaId.Kind.Video, "b")

    @Test
    fun startsOnceItPlaysAndReportsNowAndThen() {
        reports.observe(a, 0, playing = false, paused = false, nowMs = 0)
        assertEquals(emptyList<Any>(), sent)
        reports.observe(a, 500, playing = true, paused = false, nowMs = 100)
        reports.observe(a, 1_500, playing = true, paused = false, nowMs = 1_100)
        reports.observe(a, 10_600, playing = true, paused = false, nowMs = 10_200)
        assertEquals(
            listOf("a" to PlayReport(Stage.Started, 500, false), "a" to PlayReport(Stage.Progress, 10_600, false)),
            sent,
        )
    }

    @Test
    fun pausingAndPlayingAgainAreReportedAtOnce() {
        reports.observe(a, 0, playing = true, paused = false, nowMs = 0)
        reports.observe(a, 2_000, playing = false, paused = true, nowMs = 2_000)
        reports.observe(a, 2_000, playing = true, paused = false, nowMs = 3_000)
        assertEquals(listOf(Stage.Started, Stage.Progress, Stage.Progress), sent.map { it.second.stage })
        assertEquals(true, sent[1].second.paused)
        assertEquals(false, sent[2].second.paused)
    }

    @Test
    fun waitingForDataWhilePlayingIsNotAPause() {
        reports.observe(a, 0, playing = true, paused = false, nowMs = 0)
        reports.observe(a, 3_000, playing = false, paused = false, nowMs = 3_000)
        reports.observe(a, 3_000, playing = true, paused = false, nowMs = 4_000)
        assertEquals(listOf(Stage.Started), sent.map { it.second.stage })
    }

    @Test
    fun movingOnStopsTheOldItemWhereItWasLastSeen() {
        reports.observe(a, 0, playing = true, paused = false, nowMs = 0)
        reports.observe(a, 41_000, playing = true, paused = false, nowMs = 41_000)
        reports.observe(b, 0, playing = true, paused = false, nowMs = 42_000)
        assertEquals("a" to PlayReport(Stage.Stopped, 41_000, true), sent[sent.size - 2])
        assertEquals("b" to PlayReport(Stage.Started, 0, false), sent.last())
    }

    @Test
    fun anItemNeverPlayedIsNeverReported() {
        reports.observe(a, 0, playing = false, paused = false, nowMs = 0)
        reports.observe(b, 0, playing = false, paused = false, nowMs = 1)
        reports.stop()
        assertEquals(emptyList<Any>(), sent)
    }

    @Test
    fun stoppingThenPlayingAgainStartsAgain() {
        reports.observe(a, 0, playing = true, paused = false, nowMs = 0)
        reports.observe(a, 5_000, playing = false, paused = true, nowMs = 5_000)
        reports.stop()
        reports.stop()
        reports.observe(a, 0, playing = true, paused = false, nowMs = 6_000)
        assertEquals(listOf(Stage.Started, Stage.Progress, Stage.Stopped, Stage.Started), sent.map { it.second.stage })
    }
}
