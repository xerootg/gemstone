package io.github.xerootg.zunelauncher.sources.feeds

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

class FeedDatesTest {
    private fun ms(iso: String) = Instant.parse(iso).toEpochMilli()

    @Test
    fun mailStyleDatesAreReadEveryWayFeedsWriteThem() {
        assertEquals(ms("2002-10-02T13:00:00Z"), FeedDates.dateMs("Wed, 02 Oct 2002 13:00:00 GMT"))
        assertEquals(ms("2002-10-02T12:00:00Z"), FeedDates.dateMs("Wed, 2 Oct 2002 13:00:00 +0100"))
        assertEquals(ms("2002-10-02T18:00:00Z"), FeedDates.dateMs("2 Oct 2002 13:00 EST"))
        assertEquals(ms("2002-10-02T13:00:00Z"), FeedDates.dateMs("Wednesday, 02 October 02 13:00:00"))
        assertEquals(ms("2002-10-02T00:00:00Z"), FeedDates.dateMs("02 Oct 2002"))
    }

    @Test
    fun isoDatesWithAndWithoutOffsetsOrTimes() {
        assertEquals(ms("2003-12-13T18:30:02Z"), FeedDates.dateMs("2003-12-13T18:30:02Z"))
        assertEquals(ms("2003-12-13T16:30:02Z"), FeedDates.dateMs("2003-12-13T18:30:02+02:00"))
        assertEquals(ms("2003-12-13T18:30:02Z"), FeedDates.dateMs("2003-12-13T18:30:02"))
        assertEquals(ms("2003-12-13T00:00:00Z"), FeedDates.dateMs("2003-12-13"))
    }

    @Test
    fun nonsenseIsNotKnownRatherThanAFailure() {
        assertEquals(0L, FeedDates.dateMs("someday"))
        assertEquals(0L, FeedDates.dateMs("31 Feb 2020 10:00:00 GMT"))
        assertEquals(0L, FeedDates.dateMs(null))
    }

    @Test
    fun lengthsInEveryFormat() {
        assertEquals(3_723_000L, FeedDates.durationMs("1:02:03"))
        assertEquals(3_723_000L, FeedDates.durationMs("62:03"))
        assertEquals(3_723_000L, FeedDates.durationMs("3723"))
        assertEquals(3_723_500L, FeedDates.durationMs(" 3723.5 "))
        assertEquals(0L, FeedDates.durationMs("an hour"))
        assertEquals(0L, FeedDates.durationMs("1:2:3:4"))
        assertEquals(0L, FeedDates.durationMs(""))
    }
}
