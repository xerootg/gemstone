package io.github.xerootg.gemstone.clock

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.text.format.DateFormat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import io.github.xerootg.gemstone.R
import java.util.Locale

/** The clock's channels and notices: the one standing while something rings, and the one that says an alarm went unheard. */
internal object ClockNotifications {
    /** The channel of an alarm or the timer ringing, as the system settings list it. The sound is the clock's own, never the channel's. */
    const val RINGING = "ringing"

    /** The channel of what went unheard. */
    const val MISSED = "missed"

    /** The ringing notice's id. */
    internal const val RINGING_ID = 0x434c

    /** The ringing notice's group, its own, so that the system files it with nothing else. */
    private const val RingingGroup = "gemstone.ringing"

    private const val MISSED_ID = 0x434d

    /** The channels, made the first time anything is posted; the system keeps them after that. */
    fun channels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(RINGING, context.getString(R.string.ring_channel), NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(null, null)
                enableVibration(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            },
        )
        manager.createNotificationChannel(NotificationChannel(MISSED, context.getString(R.string.missed_channel), NotificationManager.IMPORTANCE_DEFAULT))
    }

    /** The notice while [waiting] rings (or, for a moment, sleeps after a snooze): full screen over a locked phone, with snooze and dismiss on it. */
    fun ringing(context: Context, clock: Clock, waiting: Waiting?): Notification {
        val alarm = clock.alarm(waiting?.alarmId)
        // One posted with nothing waiting stands for a moment only, before the service goes.
        val words = if (waiting == null) Words("alarm", "") else RingWords.ringing(alarm, clock.timer.value.name, DateFormat.is24HourFormat(context), Locale.getDefault())
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, RingActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val builder = NotificationCompat.Builder(context, RINGING)
            .setSmallIcon(R.drawable.ic_clock_notice)
            .setContentTitle(words.title)
            .setContentText(words.text)
            .setContentIntent(open)
            .setFullScreenIntent(open, true)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            // What sounds is the service's own, and the channel is already silent. The notice itself must
            // not be marked silent, though: the system would then file it with the silent ones, which never
            // open a full-screen notice, and the ringing screen would stay off a locked phone.
            .setGroup(RingingGroup)
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_ALL)
        if (alarm != null) {
            builder.addAction(0, "snooze for ${AlarmRules.SNOOZE_MINUTES} minutes", send(context, Fired.SLEEP, AlarmRules.SNOOZE_MINUTES))
        }
        if (waiting != null) builder.addAction(0, "dismiss", send(context, Fired.WAKE))
        return builder.build()
    }

    /** Says that something went unheard, opening the clock on [section] when tapped. Posted only where the launcher's notices can show. */
    fun missed(context: Context, words: Words, section: ClockSection) {
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        channels(context)
        manager.notify(
            MISSED_ID,
            NotificationCompat.Builder(context, MISSED)
                .setSmallIcon(R.drawable.ic_clock_notice)
                .setContentTitle(words.title)
                .setContentText(words.text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(words.text))
                .setContentIntent(ClockActivity.opening(context, section))
                .setAutoCancel(true)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .build(),
        )
    }

    /** Whether the launcher's notices can show at all: switched on for it, and on Android 13 and later allowed. */
    fun shown(context: Context): Boolean {
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return false
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    }

    /** A button of the ringing notice: [action] to [AlarmReceiver]. */
    private fun send(context: Context, action: String, minutes: Int = 0): PendingIntent = PendingIntent.getBroadcast(
        context, minutes,
        Intent(context, AlarmReceiver::class.java).setAction(action).putExtra(Fired.MINUTES, minutes),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}
