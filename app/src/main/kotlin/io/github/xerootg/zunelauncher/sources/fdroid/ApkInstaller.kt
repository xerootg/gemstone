package io.github.xerootg.zunelauncher.sources.fdroid

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import io.github.xerootg.zunelauncher.media.InstallStep
import io.github.xerootg.zunelauncher.sources.fetch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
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
class ApkInstaller(private val context: Context, private val http: OkHttpClient) {
    // Who is waiting on each handed-over session, and whether it updates a copy already there.
    private val waiting = ConcurrentHashMap<Int, Pair<Boolean, (InstallStep) -> Unit>>()

    suspend fun install(packageName: String, version: CatalogueVersion, updating: Boolean, step: (InstallStep) -> Unit) {
        val dir = File(context.cacheDir, "apk").apply { mkdirs() }
        val apk = File(dir, "${version.sha256.take(16)}.apk")
        try {
            step(InstallStep.Downloading(0))
            val sha256 = try {
                http.fetch(Request.Builder().url(FdroidRepo.address(version.file)).build()) { reply ->
                    if (!reply.isSuccessful) throw ServerRefused(reply.code)
                    val body = reply.body ?: throw IOException("no body")
                    apk.outputStream().use { out ->
                        copyHashed(body.byteStream(), out, version.size) { got ->
                            step(InstallStep.Downloading((got * 100 / version.size.coerceAtLeast(1)).toInt()))
                        }
                    }
                }
            } catch (e: TooLong) {
                null
            } catch (e: IOException) {
                return step(InstallStep.Failed("it could not be downloaded; tap to try again"))
            }
            step(InstallStep.Checking)
            if (sha256 == null || !sha256.equals(version.sha256, ignoreCase = true) || apk.length() != version.size) {
                return step(InstallStep.Failed("not installed: the download did not match the catalogue"))
            }
            val handed = withContext(Dispatchers.IO) {
                try {
                    handOver(packageName, apk, updating, step)
                    true
                } catch (e: IOException) {
                    false
                } catch (e: SecurityException) {
                    false
                }
            }
            step(if (handed) InstallStep.Confirming else InstallStep.Failed("the phone's installer could not be started"))
        } finally {
            apk.delete()
        }
    }

    /** The installer's answer for [session]: a request to confirm is shown to the owner, anything else ends the wait. */
    fun answer(session: Int, status: Int, confirm: Intent?) {
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            val (_, step) = waiting[session] ?: return
            if (confirm == null) {
                waiting.remove(session)
                return step(InstallStep.Failed("the phone's installer did not ask; tap to try again"))
            }
            try {
                context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (e: Exception) {
                waiting.remove(session)
                step(InstallStep.Failed("the phone's installer could not be shown; tap to try again"))
            }
            return
        }
        val (updating, step) = waiting.remove(session) ?: return
        step(installOutcome(status, updating))
    }

    private fun handOver(packageName: String, apk: File, updating: Boolean, step: (InstallStep) -> Unit) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(packageName)
            setSize(apk.length())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
        }
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { session ->
                session.openWrite("base.apk", 0, apk.length()).use { out ->
                    apk.inputStream().use { it.copyTo(out) }
                    session.fsync(out)
                }
                waiting[id] = updating to step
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
