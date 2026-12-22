package io.github.xerootg.gemstone.phone

import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.telecom.TelecomManager

/**
 * Whether this launcher is the phone: the dialer role from Android 10, which brings the calls'
 * screens with it (the in-call screen and the one an incoming call opens), and before Android 10
 * whichever app answers a number to dial.
 */
object PhoneRoles {
    fun isDialer(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            val dial = Intent(Intent.ACTION_DIAL).addCategory(Intent.CATEGORY_DEFAULT)
            return context.packageManager.resolveActivity(dial, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName == context.packageName
        }
        return context.getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_DIALER) == true
    }

    /** What a tap on the row that asks opens: Android's own question, answered in one tap. */
    fun requestIntent(context: Context): Intent? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        return context.getSystemService(RoleManager::class.java)
            ?.takeIf { it.isRoleAvailable(RoleManager.ROLE_DIALER) }
            ?.createRequestRoleIntent(RoleManager.ROLE_DIALER)
    }
}
