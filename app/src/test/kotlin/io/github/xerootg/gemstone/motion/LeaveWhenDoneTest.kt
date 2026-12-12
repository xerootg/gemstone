package io.github.xerootg.gemstone.motion

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/**
 * A page that leaves on its own once its work is done (a save, a sign-in or sign-out, an app
 * added) goes through [LocalFinish], as that work may have added, moved or removed the word that
 * was tapped to open it. Going back to that word ([LocalBack], or popping the navigator) is only
 * for the owner's own back: a back button, or the page header pressed.
 */
class LeaveWhenDoneTest {
    private val root = File("src/main/kotlin/io/github/xerootg/gemstone")

    // The back buttons, each going back only when pressed.
    private val backButtons = setOf(
        "ui/Components.kt",
        "music/NowPlayingScreen.kt",
        "pictures/ViewerControls.kt",
        "videos/VideoControls.kt",
    )

    @Test
    fun onlyTheBackButtonsGoBackToTheTappedWord() {
        val readers = root.walkTopDown().filter { it.extension == "kt" && "LocalBack.current" in it.readText() }
            .map { it.relativeTo(root).invariantSeparatorsPath }.toSet()
        assertEquals(backButtons, readers)
    }

    @Test
    fun aPageDoneWithItsWorkFinishesRatherThanPops() {
        val pops = root.resolve("MainActivity.kt").readLines().filter { "navigator.pop(" in it }.map { it.trim() }
        // The system back, and the back the pages are given; nothing else pops.
        assertEquals(listOf("if (!navigator.pop()) scope.launch { home.close() }", "LocalBack provides { navigator.pop() },"), pops)
    }
}
