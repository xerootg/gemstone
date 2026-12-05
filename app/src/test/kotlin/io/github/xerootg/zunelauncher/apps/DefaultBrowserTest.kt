package io.github.xerootg.zunelauncher.apps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DefaultBrowserTest {
    private val launchable = setOf("org.mozilla.fennec_fdroid", "com.android.chrome", "some.other")

    @Test
    fun theDefaultIsChosen() {
        assertEquals("com.android.chrome", pickBrowser("com.android.chrome", listOf("org.mozilla.fennec_fdroid", "com.android.chrome"), launchable))
    }

    @Test
    fun withNoDefaultTheFirstListedBrowserIsChosen() {
        // With no default, the system resolves to its own chooser, which is not a browser.
        assertEquals("org.mozilla.fennec_fdroid", pickBrowser("android", listOf("org.mozilla.fennec_fdroid", "com.android.chrome"), launchable))
        assertEquals("org.mozilla.fennec_fdroid", pickBrowser(null, listOf("org.mozilla.fennec_fdroid"), launchable))
    }

    @Test
    fun aBrowserWithoutALaunchScreenIsPassedOver() {
        assertEquals("com.android.chrome", pickBrowser("hidden.browser", listOf("hidden.browser", "com.android.chrome"), launchable))
    }

    @Test
    fun noBrowserMeansNone() {
        assertNull(pickBrowser(null, emptyList(), launchable))
        assertNull(pickBrowser("hidden.browser", listOf("hidden.browser"), launchable))
    }
}
