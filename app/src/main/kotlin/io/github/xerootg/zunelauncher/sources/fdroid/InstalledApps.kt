package io.github.xerootg.zunelauncher.sources.fdroid

import android.content.pm.PackageManager

/** An app as it is on the phone: the version name it shows and its version code. */
data class InstalledVersion(val name: String, val code: Long)

/** Which version of an app is on the phone, if any. */
fun interface InstalledApps {
    fun version(packageName: String): InstalledVersion?
}

/**
 * What the phone's package manager says. It answers only for apps this one can see: every app with
 * an icon to launch, and any it installed itself; one without either reads as not installed.
 */
class PhoneApps(private val packages: PackageManager) : InstalledApps {
    override fun version(packageName: String): InstalledVersion? = try {
        packages.getPackageInfo(packageName, 0).let { InstalledVersion(it.versionName.orEmpty(), it.longVersionCode) }
    } catch (e: PackageManager.NameNotFoundException) {
        null
    }
}
