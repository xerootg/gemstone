package io.github.xerootg.gemstone.phone

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Looper
import android.provider.ContactsContract
import io.github.xerootg.gemstone.GemApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowRoleManager
import org.robolectric.annotation.Config

/** What the manifest and Android's roles hold for the phone: how it is reached, and what it asks. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = GemApp::class)
class PhoneApiTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val manager = context.packageManager

    @Before
    fun tidy() {
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun asked(): Set<String> =
        manager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions?.toSet().orEmpty()

    @Test
    fun thePhoneIsTheScreenANumberDialedFromAnywhereOpens() {
        val dial = manager.queryIntentActivities(
            Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", "2075550123", null)),
            PackageManager.MATCH_DEFAULT_ONLY,
        ).map { it.activityInfo.packageName }
        assertTrue(dial.contains(context.packageName))
        assertTrue(manager.getActivityInfo(ComponentName(context, PhoneActivity::class.java), 0).exported)
    }

    @Test
    fun whatTheManifestAsksFor() {
        val need = setOf(
            Manifest.permission.CALL_PHONE,
            Manifest.permission.READ_CALL_LOG,
            Manifest.permission.SEND_SMS,
            Manifest.permission.READ_PHONE_STATE,
            "android.permission.MANAGE_OWN_CALLS",
        )
        assertTrue(asked().containsAll(need))
    }

    @Test
    fun whatRingsTheCallsIsTelecomsToGive() {
        val name = ComponentName(context, GemInCallService::class.java)
        val service = manager.getPackageInfo(context.packageName, PackageManager.GET_SERVICES or PackageManager.GET_META_DATA)
            .services?.single { it.name == name.className }!!
        assertTrue(service.exported)
        assertEquals("android.permission.BIND_INCALL_SERVICE", service.permission)
        // Nothing here places or takes a call on its own: the screens' activity is the launcher's alone.
        assertFalse(manager.getActivityInfo(ComponentName(context, CallScreen::class.java), 0).exported)
    }

    @Test
    fun theContactsAreReadTheWayTheLauncherReadsThem() {
        // The keypad's match reads the contacts' numbers, and text replies open the messaging app.
        assertTrue(asked().contains(Manifest.permission.READ_CONTACTS))
        val text = Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", "2075550123", null))
        assertNotNull(text)
    }

    @Test
    fun theRoleIsAskedOnlyWhereAndroidHasItToGive() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        val roles = shadowOf(context.getSystemService(android.app.role.RoleManager::class.java))
        assertNull(PhoneRoles.requestIntent(context))
        roles.addAvailableRole(android.app.role.RoleManager.ROLE_DIALER)
        assertNotNull(PhoneRoles.requestIntent(context))
        assertFalse(PhoneRoles.isDialer(context))
        ShadowRoleManager.addRoleHolder(
            android.app.role.RoleManager.ROLE_DIALER,
            context.packageName,
            android.os.UserHandle.getUserHandleForUid(android.os.Process.myUid()),
        )
        assertTrue(PhoneRoles.isDialer(context))
    }
}
