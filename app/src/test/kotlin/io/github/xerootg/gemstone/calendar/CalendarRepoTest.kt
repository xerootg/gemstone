package io.github.xerootg.gemstone.calendar

import android.Manifest
import android.app.Application
import android.os.Looper
import android.provider.CalendarContract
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
import java.time.Duration

/**
 * Without calendar access nothing is read and nothing fails; allowed later, it is seen at the next
 * refresh. A burst of changes, as a sync sends, asks pages to read again once.
 */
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

    @Test
    fun aBurstOfChangesIsOneReadOnceItSettles() {
        val repo = CalendarRepo(context)
        shadowOf(context).grantPermissions(Manifest.permission.READ_CALENDAR)
        repo.refresh()
        val main = shadowOf(Looper.getMainLooper())
        repeat(5) {
            context.contentResolver.notifyChange(CalendarContract.Events.CONTENT_URI, null)
            main.idleFor(Duration.ofMillis(100))
        }
        assertEquals(0, repo.changes.value)
        main.idleFor(Duration.ofMillis(500))
        assertEquals(1, repo.changes.value)
    }
}
