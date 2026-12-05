package io.github.xerootg.zunelauncher.apps

import org.junit.Assert.assertEquals
import org.junit.Test

class DefaultBrowserTest {
    private val launchable = setOf("org.example.browser", "com.android.chrome", "some.other")
    private val both = listOf("org.example.browser", "com.android.chrome")

    @Test
    fun theDefaultIsChosen() {
        assertEquals(BrowserPick.Use("com.android.chrome"), pickBrowser("com.android.chrome", both, launchable))
        assertEquals(BrowserPick.Use("org.example.browser"), pickBrowser("org.example.browser", both, launchable))
    }

    @Test
    fun withNoDefaultASoleBrowserIsChosen() {
        // With no default, the system resolves to its own chooser, which is not a browser.
        assertEquals(BrowserPick.Use("org.example.browser"), pickBrowser("android", listOf("org.example.browser"), launchable))
        assertEquals(BrowserPick.Use("org.example.browser"), pickBrowser(null, listOf("org.example.browser"), launchable))
    }

    @Test
    fun withNoDefaultAndSeveralBrowsersTheOwnerIsAsked() {
        assertEquals(BrowserPick.Chooser, pickBrowser("android", both, launchable))
        assertEquals(BrowserPick.Chooser, pickBrowser(null, both, launchable))
    }

    @Test
    fun aBrowserWithoutALaunchScreenIsPassedOver() {
        assertEquals(BrowserPick.Use("com.android.chrome"), pickBrowser("hidden.browser", listOf("hidden.browser", "com.android.chrome"), launchable))
        assertEquals(BrowserPick.Use("com.android.chrome"), pickBrowser("android", listOf("hidden.browser", "com.android.chrome"), launchable))
    }

    @Test
    fun noBrowserMeansNone() {
        assertEquals(BrowserPick.None, pickBrowser(null, emptyList(), launchable))
        assertEquals(BrowserPick.None, pickBrowser("android", emptyList(), launchable))
        assertEquals(BrowserPick.None, pickBrowser("hidden.browser", listOf("hidden.browser"), launchable))
    }
}
