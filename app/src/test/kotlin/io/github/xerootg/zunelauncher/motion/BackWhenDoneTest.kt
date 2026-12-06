package io.github.xerootg.zunelauncher.motion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackWhenDoneTest {
    private var inFront = true
    private var backs = 0
    private val leave = BackWhenDone({ inFront }) { backs++ }

    @Test
    fun goesBackOnceTheWorkIsDone() {
        assertTrue(leave.start())
        assertTrue(leave.leaving)
        leave.done()
        assertEquals(1, backs)
    }

    @Test
    fun aSecondTapStartsNothing() {
        assertTrue(leave.start())
        assertFalse(leave.start())
    }

    @Test
    fun aBackPressedMeanwhileIsNotFollowedByAnother() {
        leave.start()
        // The system back took the page away while the work ran.
        inFront = false
        leave.done()
        assertEquals(0, backs)
    }
}
