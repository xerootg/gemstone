package io.github.xerootg.zunelauncher.motion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AccelTest {
    @Test
    fun startsSlowAndEndsAtOne() {
        val accel = Accel.Firm
        assertEquals(0f, accel.transform(0f), 0f)
        assertEquals(1f, accel.transform(1f), 0f)
        // Halfway through, far less than halfway along; the settle mirrors it.
        assertTrue(accel.transform(0.5f) < 0.25f)
        assertEquals(1f - accel.transform(0.5f), Settle.Firm.transform(0.5f), 0.0001f)
    }
}
