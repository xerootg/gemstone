package io.github.xerootg.zunelauncher.sources.fdroid

import android.content.pm.PackageInstaller
import io.github.xerootg.zunelauncher.media.InstallStep

/**
 * What the phone's installer said, as one line. [updating] is set when a copy of the app was
 * already on the phone: a conflict then nearly always means that copy came from somewhere else
 * and is signed with another key, which the system will not replace, and the line says so.
 */
fun installOutcome(status: Int, updating: Boolean): InstallStep = when (status) {
    PackageInstaller.STATUS_SUCCESS -> InstallStep.Done
    PackageInstaller.STATUS_FAILURE_ABORTED -> InstallStep.Failed("not installed: it was cancelled", cancelled = true)
    PackageInstaller.STATUS_FAILURE_CONFLICT -> InstallStep.Failed(
        if (updating) {
            "the system will not update it: the copy on this phone came from elsewhere and is signed differently"
        } else {
            "the system will not install it: another copy of it on this phone is in the way"
        },
    )
    PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> InstallStep.Failed("the system says this phone cannot run it")
    PackageInstaller.STATUS_FAILURE_STORAGE -> InstallStep.Failed("not installed: there is not enough room on the phone")
    PackageInstaller.STATUS_FAILURE_BLOCKED -> InstallStep.Failed("the system blocked installing it")
    PackageInstaller.STATUS_FAILURE_INVALID -> InstallStep.Failed("the system says the file is not a working app")
    else -> InstallStep.Failed("the system could not install it")
}
