package io.github.xerootg.zunelauncher.offline

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.annotation.OptIn
import androidx.core.app.NotificationCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.exoplayer.scheduler.PlatformScheduler
import androidx.media3.exoplayer.scheduler.Requirements
import androidx.media3.exoplayer.scheduler.Scheduler
import io.github.xerootg.zunelauncher.MainActivity
import io.github.xerootg.zunelauncher.R
import io.github.xerootg.zunelauncher.ZuneApp

/**
 * Keeps the app running while kept items download, with the system's quiet notification of how
 * far they have got, and starts again by itself (through the system's job scheduler) when a
 * connection that may be used comes back or the phone restarts with downloads left. The
 * notification names no item: only how many are left, or what they wait for.
 */
@OptIn(UnstableApi::class)
class KeepService : DownloadService(NOTIFICATION_ID, DEFAULT_FOREGROUND_NOTIFICATION_UPDATE_INTERVAL, CHANNEL, R.string.keep_channel, 0) {
    override fun getDownloadManager(): DownloadManager = (application as ZuneApp).offline.downloads

    override fun getScheduler(): Scheduler = PlatformScheduler(this, JOB_ID)

    override fun getForegroundNotification(downloads: MutableList<Download>, notMetRequirements: Int): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val going = downloads.filter { it.state == Download.STATE_DOWNLOADING || it.state == Download.STATE_QUEUED || it.state == Download.STATE_RESTARTING }
        val percents = going.map { it.percentDownloaded }.filter { it >= 0f }
        val builder = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_keep)
            .setContentIntent(open)
            .setContentTitle(titleOf(going.mapNotNull { OfflineRules.itemOf(it.request.id) }.distinct().size, notMetRequirements))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
        if (notMetRequirements == 0 && going.isNotEmpty()) {
            builder.setProgress(100, if (percents.isEmpty()) 0 else percents.average().toInt(), percents.isEmpty())
        }
        return builder.build()
    }

    // What waits, or how much is left, in the launcher's plain words.
    private fun titleOf(left: Int, notMet: Int): String = when {
        notMet and Requirements.NETWORK_UNMETERED != 0 && notMet and Requirements.NETWORK == 0 -> "waiting for wi-fi to keep audio on the phone"
        notMet != 0 -> "waiting for a connection to keep audio on the phone"
        left == 1 -> "keeping one item on the phone"
        else -> "keeping $left items on the phone"
    }

    companion object {
        private const val NOTIFICATION_ID = 0x4b45
        private const val JOB_ID = 0x4b45
        private const val CHANNEL = "keeping"

        // What the job scheduler starts the service with, as the manifest lists it.
        private const val RESTART = "androidx.media3.exoplayer.downloadService.action.RESTART"

        /**
         * Starts the service now, or, when Android does not allow that (the app is in the
         * background), has the job scheduler start it once [requirements] are met. Until the
         * service runs the downloads stay paused, and its own scheduler is set up only once it
         * has run, so the job is asked for here.
         */
        internal fun startOrLater(context: Context, requirements: Requirements) {
            try {
                DownloadService.start(context, KeepService::class.java)
            } catch (e: IllegalStateException) {
                PlatformScheduler(context, JOB_ID).schedule(requirements, context.packageName, RESTART)
            }
        }
    }
}
