package io.github.xerootg.zunelauncher.sources.fdroid

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import io.github.xerootg.zunelauncher.media.InstallStep
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * Puts an app from the catalogue on the phone, only ever through the phone's own installer and
 * only with the owner's say. Its file is downloaded over https into the app's private cache, and
 * handed over only if its SHA-256 and size are exactly those of the verified catalogue; the
 * session asks for the owner's confirmation even where the system would let an update through
 * without it. The file is removed once handed over, and whenever anything fails.
 *
 * The installer answers later, through [InstallReceiver], which passes the answer to [answer].
 */
class ApkInstaller(private val context: Context, private val http: OkHttpClient) : Installs {
    // Who is waiting on each handed-over session: for which app, and whether it updates a copy already there.
    private class Waiting(val packageName: String, val updating: Boolean, val step: (InstallStep) -> Unit)

    private val waiting = ConcurrentHashMap<Int, Waiting>()

    // Files left from a download the process died in the middle of are cleared before the first one.
    private var swept = false

    override suspend fun install(packageName: String, version: CatalogueVersion, updating: Boolean, step: (InstallStep) -> Unit) {
        val dir = File(context.cacheDir, "apk")
        synchronized(this) {
            if (!swept) dir.listFiles()?.forEach(File::delete)
            swept = true
            dir.mkdirs()
        }
        val apk = File(dir, "${version.sha256.take(16)}.apk")
        forgetEarlier(packageName)
        try {
            step(InstallStep.Downloading(0))
            val matched = try {
                downloadChecked(http, FdroidRepo.address(version.file), apk, version.sha256, version.size) { got ->
                    step(InstallStep.Downloading((got * 100 / version.size.coerceAtLeast(1)).toInt()))
                }
            } catch (e: IOException) {
                return step(InstallStep.Failed("it could not be downloaded; tap to try again"))
            }
            if (!matched) return step(InstallStep.Failed("not installed: the download did not match the catalogue"))
            step(InstallStep.Checking)
            val handed = withContext(Dispatchers.IO) {
                try {
                    handOver(packageName, apk, updating, step)
                    true
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Besides failed writes, the installer refuses sessions it has too many of, or parameters it dislikes.
                    false
                }
            }
            if (!handed) step(InstallStep.Failed("the phone's installer could not be started"))
        } finally {
            apk.delete()
        }
    }

    // A new try supersedes a session the owner never answered: it is abandoned, so its late answer
    // cannot overwrite how the new one goes.
    private fun forgetEarlier(packageName: String) {
        for ((id, earlier) in waiting) {
            if (earlier.packageName != packageName || !waiting.remove(id, earlier)) continue
            runCatching { context.packageManager.packageInstaller.abandonSession(id) }
        }
    }

    /**
     * The installer's answer for [session]: a request to confirm is shown to the owner, anything
     * else ends the wait. A request for a session no one here waits on, because the launcher was
     * restarted since it was handed over, is still shown while the session is open, so an install
     * the owner started is not lost; there is just no page line to update.
     */
    fun answer(session: Int, status: Int, confirm: Intent?) {
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            val step = waiting[session]?.step
            if (step == null && runCatching { context.packageManager.packageInstaller.getSessionInfo(session) }.getOrNull() == null) return
            val failed: (String) -> Unit = { line ->
                waiting.remove(session)
                step?.invoke(InstallStep.Failed(line))
            }
            if (confirm == null) return failed("the phone's installer did not ask; tap to try again")
            try {
                context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (e: Exception) {
                failed("the phone's installer could not be shown; tap to try again")
            }
            return
        }
        val done = waiting.remove(session) ?: return
        done.step(installOutcome(status, done.updating))
    }

    private fun handOver(packageName: String, apk: File, updating: Boolean, step: (InstallStep) -> Unit) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(packageName)
            setSize(apk.length())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
            // Installed at the owner's asking from a catalogue, not opened as a loose file, which
            // the system holds to stricter rules about the settings an app may be granted.
            setInstallReason(PackageManager.INSTALL_REASON_USER)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) setPackageSource(PackageInstaller.PACKAGE_SOURCE_STORE)
        }
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { session ->
                session.openWrite("base.apk", 0, apk.length()).use { out ->
                    apk.inputStream().use { it.copyTo(out) }
                    session.fsync(out)
                }
                waiting[id] = Waiting(packageName, updating, step)
                // Said before committing, so an answer that comes straight back is not overwritten.
                step(InstallStep.Confirming)
                val reply = Intent(context, InstallReceiver::class.java).setPackage(context.packageName)
                // Mutable, as the installer fills in its answer; explicit, so only this app hears it.
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
                session.commit(PendingIntent.getBroadcast(context, id, reply, flags).intentSender)
            }
        } catch (e: Exception) {
            waiting.remove(id)
            runCatching { installer.abandonSession(id) }
            throw e
        }
    }
}
