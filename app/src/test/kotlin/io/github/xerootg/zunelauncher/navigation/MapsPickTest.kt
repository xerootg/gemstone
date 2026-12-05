package io.github.xerootg.zunelauncher.navigation

import io.github.xerootg.zunelauncher.apps.AppPick
import io.github.xerootg.zunelauncher.apps.pickDefaultApp
import org.junit.Assert.assertEquals
import org.junit.Test

/** The maps app goes by the same rule as the browser: the default, else a sole app, else ask. */
class MapsPickTest {
    private val launchable = setOf(GOOGLE_MAPS, "net.osmand", "some.other")
    private val both = listOf(GOOGLE_MAPS, "net.osmand")

    @Test
    fun theDefaultIsChosen() {
        assertEquals(AppPick.Use("net.osmand"), pickDefaultApp("net.osmand", both, launchable))
        assertEquals(AppPick.Use(GOOGLE_MAPS), pickDefaultApp(GOOGLE_MAPS, both, launchable))
    }

    @Test
    fun oneMapsAppIsUsedWithoutADefault() {
        assertEquals(AppPick.Use("net.osmand"), pickDefaultApp("android", listOf("net.osmand"), launchable))
        assertEquals(AppPick.Use("net.osmand"), pickDefaultApp(null, listOf("net.osmand"), launchable))
    }

    @Test
    fun severalWithNoDefaultAskTheOwner() {
        assertEquals(AppPick.Chooser, pickDefaultApp("android", both, launchable))
        assertEquals(AppPick.Chooser, pickDefaultApp(null, both, launchable))
    }

    @Test
    fun anAppWithNoLaunchScreenIsPassedOver() {
        assertEquals(AppPick.Use(GOOGLE_MAPS), pickDefaultApp("hidden.maps", listOf("hidden.maps", GOOGLE_MAPS), launchable))
    }

    @Test
    fun noMapsAppMeansNone() {
        assertEquals(AppPick.None, pickDefaultApp(null, emptyList(), launchable))
        assertEquals(AppPick.None, pickDefaultApp("hidden.maps", listOf("hidden.maps"), launchable))
    }
}
