package io.github.xerootg.gemstone.calendar

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Instances
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

/**
 * The phone's own calendar, read through its calendar provider: every account the phone syncs
 * (Google Calendar's included) lands there, so nothing here signs in or goes online. Only the
 * calendars the owner keeps visible are read. Events are only read; opening one or adding one
 * hands over to the calendar app. Titles and places are shown on screen only, never logged.
 */
class CalendarRepo(private val context: Context) {
    private val _granted = MutableStateFlow(false)
    val granted: StateFlow<Boolean> = _granted

    /**
     * Goes up once the calendar has changed, as when it syncs, so pages read again. A sync sends
     * a burst of changes; it goes up once the burst has been quiet for [Settle], so a page reads
     * once for the burst rather than starting a read for every change in it.
     */
    private val _changes = MutableStateFlow(0)
    val changes: StateFlow<Int> = _changes

    private val main = Handler(Looper.getMainLooper())
    private val bump = Runnable { _changes.value++ }
    private var watching = false
    private val observer = object : ContentObserver(main) {
        override fun onChange(selfChange: Boolean) {
            main.removeCallbacks(bump)
            main.postDelayed(bump, Settle)
        }
    }

    /** Asks again whether the calendar may be read, and starts watching it once it may. Main thread. */
    fun refresh() {
        val now = context.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED
        if (now && !watching) {
            watching = try {
                context.contentResolver.registerContentObserver(CalendarContract.CONTENT_URI, true, observer)
                true
            } catch (e: SecurityException) {
                Log.w(TAG, "cannot watch the calendar: ${e.javaClass.simpleName}")
                false
            }
        }
        _granted.value = now
    }

    /**
     * Every occurrence on a visible calendar that overlaps [from] until [to] (milliseconds), in
     * the order they begin. Empty without access, or when the calendar cannot be read.
     */
    suspend fun read(from: Long, to: Long): List<CalendarEvent> = withContext(Dispatchers.IO) {
        if (!_granted.value) return@withContext emptyList()
        val uri = Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, from)
            ContentUris.appendId(it, to)
        }.build()
        val found = ArrayList<CalendarEvent>()
        try {
            context.contentResolver.query(uri, Projection, "${Instances.VISIBLE} = 1", null, "${Instances.BEGIN} ASC")?.use { cursor ->
                while (cursor.moveToNext()) {
                    found += CalendarEvent(
                        id = cursor.getLong(0),
                        begin = cursor.getLong(1),
                        end = cursor.getLong(2),
                        title = cursor.getString(3).orEmpty(),
                        place = cursor.getString(4).orEmpty(),
                        allDay = cursor.getInt(5) != 0,
                        color = cursor.getInt(6),
                    )
                }
            }
        } catch (e: Exception) {
            // The kind of failure only: a message could carry what was asked for.
            Log.w(TAG, "calendar query failed: ${e.javaClass.simpleName}")
        }
        found
    }

    /** Whether a calendar app is there to open events in, add them with, and open at its first screen ([openApp]). */
    fun hasCalendarApp(): Boolean = Intent(Intent.ACTION_INSERT, Events.CONTENT_URI).resolveActivity(context.packageManager) != null

    /** Opens [event] in the calendar app, at this occurrence of it. */
    fun open(event: CalendarEvent) = start(
        Intent(Intent.ACTION_VIEW, ContentUris.withAppendedId(Events.CONTENT_URI, event.id))
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, event.begin)
            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, event.end),
    )

    /** Opens the calendar app's screen for a new event an hour long from [begin]; the app saves it, not the launcher. */
    fun add(begin: Long) = start(
        Intent(Intent.ACTION_INSERT, Events.CONTENT_URI)
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, begin)
            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, begin + HOUR),
    )

    /**
     * Opens the calendar app at its own first screen: the phone's default one, or Android asks
     * which. An app that adds events but does not say it is a calendar app is opened as its icon
     * would be, so a button that [hasCalendarApp] lets through always opens something.
     */
    fun openApp() = start(appIntent())

    private fun appIntent(): Intent {
        val packages = context.packageManager
        val selector = calendarAppIntent()
        if (selector.resolveActivity(packages) != null) return selector
        val adder = Intent(Intent.ACTION_INSERT, Events.CONTENT_URI).resolveActivity(packages)?.packageName
        return adder?.let(packages::getLaunchIntentForPackage) ?: selector
    }

    private fun start(intent: Intent) {
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: ActivityNotFoundException) {
            Log.w(TAG, "no calendar app to hand over to")
        }
    }

    private companion object {
        const val TAG = "CalendarRepo"
        const val HOUR = 60 * 60 * 1000L
        const val Settle = 500L

        // In the order the reader takes them. The display colour is the event's own, or else its calendar's.
        val Projection = arrayOf(
            Instances.EVENT_ID,
            Instances.BEGIN,
            Instances.END,
            Instances.TITLE,
            Instances.EVENT_LOCATION,
            Instances.ALL_DAY,
            Instances.DISPLAY_COLOR,
        )
    }
}
