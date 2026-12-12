package io.github.xerootg.gemstone.net

import org.junit.Assert.assertEquals
import org.junit.Test

class ReachLinesTest {
    private val now = 10_000_000_000L

    @Test
    fun howOldWhatIsShownIsSaidInOneShortLine() {
        assertEquals("offline · showing what was saved 2 h ago", keptLine(OFFLINE, now - 2 * 3_600_000L - 59_000, now))
        assertEquals("server unreachable · showing what was saved 5 min ago", keptLine(UNREACHABLE, now - 5 * 60_000L, now))
        assertEquals("offline · showing what was saved moments ago", keptLine(OFFLINE, now - 30_000L, now))
        assertEquals("offline · showing what was saved 3 days ago", keptLine(OFFLINE, now - 3 * 86_400_000L, now))
        assertEquals("offline", keptLine(OFFLINE, null, now))
    }
}
