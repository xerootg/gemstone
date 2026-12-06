package io.github.xerootg.zunelauncher.sources.fdroid

import android.content.pm.PackageManager

/** An app as it is on the phone: the version name it shows and its version code. */
data class InstalledVersion(val name: String, val code: Long)

/** Which version of an app is on the phone, if any, and which keys it is signed with. */
fun interface InstalledApps {
    fun version(packageName: String): InstalledVersion?

    /** The SHA-256 fingerprints of the certificates the copy on the phone is signed with, lower-case hex; empty when not known. */
    fun signers(packageName: String): List<String> = emptyList()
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

    // The keys the app's current files are signed with, not older ones it rotated away from: an
    // update has to be signed with these.
    override fun signers(packageName: String): List<String> = try {
        packages.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo
            ?.apkContentsSigners.orEmpty().map { sha256Hex(it.toByteArray()) }
    } catch (e: PackageManager.NameNotFoundException) {
        emptyList()
    }
}
