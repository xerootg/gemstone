package io.github.xerootg.gemstone.calendar

import android.Manifest
import android.app.Application
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Without calendar access nothing is read and nothing fails; allowed later, it is seen at the next refresh. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class CalendarRepoTest {
    private val context = RuntimeEnvironment.getApplication()

    @Test
    fun withoutAccessItReadsNothingAndSaysSo() = runBlocking {
        val repo = CalendarRepo(context)
        repo.refresh()
        assertFalse(repo.granted.value)
        assertEquals(emptyList<CalendarEvent>(), repo.read(0L, Long.MAX_VALUE / 2))
    }

    @Test
    fun accessAllowedLaterIsSeenAtTheNextRefresh() = runBlocking {
        val repo = CalendarRepo(context)
        repo.refresh()
        shadowOf(context).grantPermissions(Manifest.permission.READ_CALENDAR)
        repo.refresh()
        assertTrue(repo.granted.value)
        // No calendar here to read: still a list, never a failure.
        assertEquals(emptyList<CalendarEvent>(), repo.read(0L, 1L))
        shadowOf(context).denyPermissions(Manifest.permission.READ_CALENDAR)
        repo.refresh()
        assertFalse(repo.granted.value)
    }
}
