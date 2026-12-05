package io.github.xerootg.zunelauncher.apps

import org.junit.Assert.assertEquals
import org.junit.Test

class DefaultBrowserTest {
    private val launchable = setOf("org.example.browser", "com.android.chrome", "some.other")
    private val both = listOf("org.example.browser", "com.android.chrome")

    @Test
    fun theDefaultIsChosen() {
        assertEquals(AppPick.Use("com.android.chrome"), pickDefaultApp("com.android.chrome", both, launchable))
        assertEquals(AppPick.Use("org.example.browser"), pickDefaultApp("org.example.browser", both, launchable))
    }

    @Test
    fun withNoDefaultASoleBrowserIsChosen() {
        // With no default, the system resolves to its own chooser, which is not a browser.
        assertEquals(AppPick.Use("org.example.browser"), pickDefaultApp("android", listOf("org.example.browser"), launchable))
        assertEquals(AppPick.Use("org.example.browser"), pickDefaultApp(null, listOf("org.example.browser"), launchable))
    }

    @Test
    fun withNoDefaultAndSeveralBrowsersTheOwnerIsAsked() {
        assertEquals(AppPick.Chooser, pickDefaultApp("android", both, launchable))
        assertEquals(AppPick.Chooser, pickDefaultApp(null, both, launchable))
    }

    @Test
    fun aBrowserWithoutALaunchScreenIsPassedOver() {
        assertEquals(AppPick.Use("com.android.chrome"), pickDefaultApp("hidden.browser", listOf("hidden.browser", "com.android.chrome"), launchable))
        assertEquals(AppPick.Use("com.android.chrome"), pickDefaultApp("android", listOf("hidden.browser", "com.android.chrome"), launchable))
    }

    @Test
    fun noBrowserMeansNone() {
        assertEquals(AppPick.None, pickDefaultApp(null, emptyList(), launchable))
        assertEquals(AppPick.None, pickDefaultApp("android", emptyList(), launchable))
        assertEquals(AppPick.None, pickDefaultApp("hidden.browser", listOf("hidden.browser"), launchable))
    }
}
