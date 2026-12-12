package io.github.xerootg.gemstone.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import io.github.xerootg.gemstone.TestRecomposer
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

/**
 * A twist brought back from saved state, as after the screen was away or the launcher was closed
 * and opened again, when its sections changed meanwhile: it comes back on the section it was on,
 * by name, and that section has what it held.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp")
class GemPivotRestoreTest {
    @get:Rule
    val screen = TestRecomposer()

    private class Seen(tabs: List<String>) {
        val tabs = mutableStateOf(tabs)

        // Saved state comes from here; a new one, made from what the last one saved, brings
        // the twist back as a fresh composition once it has been away.
        val registry = mutableStateOf(SaveableStateRegistry(null) { true })
        val shown = mutableStateOf(true)
        lateinit var pivot: PivotState

        // Each section's content as it is composed, by name, with the mark it was first given.
        val composed = mutableListOf<Pair<String, Int>>()
        var nextMark = 0
    }

    private fun compose(tabs: List<String>): Pair<ActivityController<ComponentActivity>, Seen> {
        val seen = Seen(tabs)
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller.get().setContent(screen.recomposer) {
            if (seen.shown.value) {
                CompositionLocalProvider(LocalSaveableStateRegistry provides seen.registry.value) {
                    seen.pivot = rememberPivotState { seen.tabs.value.size }
                    Box(Modifier.fillMaxSize()) {
                        GemPivot(seen.tabs.value, pivot = seen.pivot) { section ->
                            val mark = rememberSaveable { seen.nextMark++ }
                            val shown = seen.tabs.value[section] to mark
                            if (seen.composed.lastOrNull() != shown) seen.composed += shown
                        }
                    }
                }
            }
        }
        settleScreen(controller)
        return controller to seen
    }

    /** Saves the twist, takes it away, and brings it back with [tabs] as its sections now. */
    private fun bringBack(controller: ActivityController<ComponentActivity>, seen: Seen, tabs: List<String>) {
        val saved = seen.registry.value.performSave()
        seen.shown.value = false
        settleScreen(controller)
        seen.composed.clear()
        Snapshot.withMutableSnapshot {
            seen.tabs.value = tabs
            seen.registry.value = SaveableStateRegistry(saved) { true }
            seen.shown.value = true
        }
        settleScreen(controller)
    }

    @Test
    fun aSectionAddedBeforeItWhileAwayStillBringsItBackOnItsSection() {
        val (controller, seen) = compose(listOf("albums", "artists", "songs"))
        try {
            screen.launch { seen.pivot.scrollTo(2) }
            settleScreen(controller)
            val songs = seen.composed.last { it.first == "songs" }.second
            bringBack(controller, seen, listOf("playlists", "albums", "artists", "songs"))
            assertEquals(3, seen.pivot.section)
            assertEquals(3, seen.pivot.settledSection)
            // Straight onto it, with what it held: the section the saved page reads as now
            // ("artists") is never shown on the way.
            assertEquals(listOf("songs" to songs), seen.composed)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun aSectionGoneWhileAwayLeavesItOnTheSamePlaceInTheList() {
        val (controller, seen) = compose(listOf("albums", "artists", "songs", "genres"))
        try {
            screen.launch { seen.pivot.scrollTo(2) }
            settleScreen(controller)
            bringBack(controller, seen, listOf("albums", "artists", "genres"))
            assertEquals(2, seen.pivot.section)
            assertEquals(listOf("genres"), seen.composed.map { it.first }.distinct())
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun aRepeatedNameBringsItBackOnTheSameRepeat() {
        val (controller, seen) = compose(listOf("all", "new", "all"))
        try {
            screen.launch { seen.pivot.scrollTo(2) }
            settleScreen(controller)
            val second = seen.composed.last { it.first == "all" }.second
            bringBack(controller, seen, listOf("top", "all", "new", "all"))
            assertEquals(3, seen.pivot.section)
            assertEquals(listOf("all" to second), seen.composed)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun unchangedSectionsBringItBackWhereItWas() {
        val (controller, seen) = compose(listOf("albums", "artists", "songs"))
        try {
            screen.launch { seen.pivot.scrollTo(1) }
            settleScreen(controller)
            val page = seen.pivot.pager.currentPage
            bringBack(controller, seen, listOf("albums", "artists", "songs"))
            assertEquals(page, seen.pivot.pager.currentPage)
            assertEquals(1, seen.pivot.section)
        } finally {
            controller.pause().stop().destroy()
        }
    }
}
