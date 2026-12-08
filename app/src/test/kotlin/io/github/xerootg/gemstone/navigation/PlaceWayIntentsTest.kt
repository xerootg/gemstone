package io.github.xerootg.gemstone.navigation

import android.app.Application
import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A place taken one way asks only that way's app, by each of its addresses in turn, in a task of its own. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class PlaceWayIntentsTest {
    private val work = Place("p1", "work", "1 Main St")
    private val home = Place("p2", "home", "47.6, -122.3")

    private fun intents(way: Way, place: Place) = wayIntents(way, place).map { it.`package` to it.data.toString() }

    @Test
    fun eachIntentViewsAnAddressHeldToTheWaysAppInANewTask() {
        for (way in listOf(Way(GOOGLE_MAPS, Mode.Walk), Way(GOOGLE_MAPS, Mode.Transit), Way(GOOGLE_MAPS, Mode.Drive), Way(WAZE, Mode.Drive), Way("net.osmand", Mode.Show))) {
            val all = wayIntents(way, work)
            assertTrue(all.isNotEmpty())
            for (intent in all) {
                assertEquals(Intent.ACTION_VIEW, intent.action)
                assertEquals(way.pkg, intent.`package`)
                assertTrue(intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
            }
        }
    }

    @Test
    fun eachSupportedWayAsksForItsOwnModeFirst() {
        val maps = "https://www.google.com/maps/dir/?api=1&destination=1%20Main%20St"
        val geo = "geo:0,0?q=1%20Main%20St"
        assertEquals(listOf(GOOGLE_MAPS to "$maps&travelmode=walking&dir_action=navigate", GOOGLE_MAPS to geo), intents(Way(GOOGLE_MAPS, Mode.Walk), work))
        assertEquals(listOf(GOOGLE_MAPS to "$maps&travelmode=transit", GOOGLE_MAPS to geo), intents(Way(GOOGLE_MAPS, Mode.Transit), work))
        assertEquals(listOf(GOOGLE_MAPS to "$maps&travelmode=driving&dir_action=navigate", GOOGLE_MAPS to geo), intents(Way(GOOGLE_MAPS, Mode.Drive), work))
        assertEquals(listOf(WAZE to "https://waze.com/ul?ll=47.6,-122.3&navigate=yes", WAZE to "geo:47.6,-122.3?q=47.6,-122.3(home)"), intents(Way(WAZE, Mode.Drive), home))
        assertEquals(listOf("net.osmand" to geo), intents(Way("net.osmand", Mode.Show), work))
    }

    @Test
    fun anAppThatTakesNoPlaceIsAskedForNothing() {
        // With no address to hand over, the app itself is opened instead.
        assertEquals(emptyList<Intent>(), wayIntents(Way("org.onebusaway.android", Mode.Open), home))
    }
}
