package io.github.xerootg.zunelauncher.offline

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.os.PersistableBundle
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.exoplayer.scheduler.Requirements
import androidx.media3.exoplayer.scheduler.Scheduler

/**
 * Has the system's job scheduler start the keep service once a connection kept items may use is
 * there, also after the phone restarts. Media3's own scheduler does the same, but starts the
 * service with no guard: from Android 12 a job is not allowed to start a foreground service while
 * the launcher is not in front, and that refusal would end the launcher. Only the network is
 * asked for, as keeping needs nothing else.
 */
@OptIn(UnstableApi::class)
internal class KeepScheduler(context: Context) : Scheduler {
    private val context = context.applicationContext
    private val jobs = this.context.getSystemService(JobScheduler::class.java)

    // The service is always the keep service, so where to send it is not needed.
    override fun schedule(requirements: Requirements, servicePackage: String, serviceAction: String): Boolean = schedule(requirements)

    /** Asks for the job, replacing any asked for before, to run once [requirements] are met. */
    fun schedule(requirements: Requirements): Boolean {
        val wanted = requirements.filterRequirements(SUPPORTED)
        val job = JobInfo.Builder(JOB_ID, ComponentName(context, KeepJob::class.java))
            .setRequiredNetworkType(if (wanted.isUnmeteredNetworkRequired) JobInfo.NETWORK_TYPE_UNMETERED else JobInfo.NETWORK_TYPE_ANY)
            .setPersisted(true)
            .setExtras(PersistableBundle().apply { putInt(REQUIREMENTS, wanted.requirements) })
            .build()
        return jobs?.schedule(job) == JobScheduler.RESULT_SUCCESS
    }

    override fun cancel(): Boolean {
        jobs?.cancel(JOB_ID)
        return true
    }

    override fun getSupportedRequirements(requirements: Requirements): Requirements = requirements.filterRequirements(SUPPORTED)

    companion object {
        const val JOB_ID = 0x4b45
        const val REQUIREMENTS = "requirements"
        const val SUPPORTED = Requirements.NETWORK or Requirements.NETWORK_UNMETERED
    }
}

/**
 * The job [KeepScheduler] asks for: starts the keep service when its connection is there. When
 * Android will not let it start now (the launcher is in the background), the job is tried again
 * later, and the launcher also starts the service each time it comes to the front.
 */
@OptIn(UnstableApi::class)
class KeepJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        val requirements = Requirements(params.extras.getInt(KeepScheduler.REQUIREMENTS))
        val started = requirements.getNotMetRequirements(this) == 0 && try {
            DownloadService.startForeground(this, KeepService::class.java)
            true
        } catch (e: IllegalStateException) {
            // ForegroundServiceStartNotAllowedException is one of these.
            Log.i(TAG, "cannot start keeping now: ${e.javaClass.simpleName}")
            false
        }
        // Started, the service sets up the next job itself; otherwise this one is tried again.
        jobFinished(params, !started)
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = false

    private companion object {
        const val TAG = "KeepJob"
    }
}
