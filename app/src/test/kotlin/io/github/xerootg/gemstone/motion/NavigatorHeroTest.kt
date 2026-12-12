package io.github.xerootg.gemstone.motion

import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.ui.geometry.Rect
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Which tapped word the header flies with on the way back: the one on the screen landed on, and
 * none when the screen landed on is not the one the word was tapped on, or a flow has finished.
 */
class NavigatorHeroTest {
    /** Frames that never come, so a transition, once started, stays running to be looked at. */
    private object Stopped : MonotonicFrameClock {
        override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R = awaitCancellation()
    }

    private val scope = CoroutineScope(Dispatchers.Unconfined + Stopped)
    private val word = Rect(10f, 200f, 90f, 230f)

    @After
    fun stop() = scope.cancel()

    /** A stack of root, a, b, c, each opened from a word on the screen beneath it. */
    private fun deep(): GemNavigator<String> = GemNavigator(scope, "root").apply {
        push("a", HeroOrigin("to a", word))
        push("b", HeroOrigin("to b", word))
        push("c", HeroOrigin("to c", word))
    }

    private fun GemNavigator<String>.arriving() = transitionScope(running!!.to, 1080f, 1920f)
    private fun GemNavigator<String>.leaving() = transitionScope(running!!.from, 1080f, 1920f)

    @Test
    fun oneBackReturnsTheHeaderIntoTheWordThatOpenedThePage() {
        val nav = deep()
        nav.pop()
        assertEquals(Phase.ExitBack, nav.leaving().phase)
        assertEquals("to c", nav.leaving().hero?.key)
        assertEquals(word, nav.leaving().hero?.bounds)
        assertEquals("to c", nav.arriving().hiddenHeroKey)
    }

    @Test
    fun goingBackTwoLevelsReturnsToTheDefaultPlaceAndHidesNothing() {
        val nav = deep()
        nav.pop(2)
        assertEquals("a", nav.running!!.to.screen)
        assertNull(nav.leaving().hero)
        assertNull(nav.arriving().hero)
        assertNull(nav.arriving().hiddenHeroKey)
    }

    @Test
    fun goingBackToTheRootFromDeeperHidesNothingOnTheMenu() {
        val nav = deep()
        nav.popToRoot()
        assertEquals("root", nav.running!!.to.screen)
        assertNull(nav.leaving().hero)
        assertNull(nav.arriving().hiddenHeroKey)
    }

    @Test
    fun goingBackToTheRootFromOneLevelUpStillReturnsIntoItsWord() {
        val nav = GemNavigator(scope, "root").apply { push("a", HeroOrigin("to a", word)) }
        nav.popToRoot()
        assertEquals("to a", nav.leaving().hero?.key)
        assertEquals("to a", nav.arriving().hiddenHeroKey)
    }

    @Test
    fun aFinishedFlowReturnsToTheDefaultPlace() {
        val nav = deep()
        nav.finish()
        assertEquals("b", nav.running!!.to.screen)
        assertNull(nav.leaving().hero)
        assertNull(nav.arriving().hiddenHeroKey)
    }

    @Test
    fun goingForwardTheArrivingHeaderFliesFromTheTappedWord() {
        val nav = deep()
        assertEquals("to c", nav.arriving().hero?.key)
        assertEquals("to c", nav.leaving().hiddenHeroKey)
        assertNull(nav.leaving().hero)
    }

    @Test
    fun onceTheScreenChangesSizeTheHeaderReturnsToTheDefaultPlace() {
        val nav = deep()
        nav.forgetPlaces()
        nav.pop()
        assertNull(nav.leaving().hero)
        assertNull(nav.arriving().hiddenHeroKey)
    }

    @Test
    fun aTransitionAlreadyRunningKeepsItsWordWhenPlacesAreForgotten() {
        val nav = deep()
        nav.forgetPlaces()
        assertEquals("to c", nav.arriving().hero?.key)
    }
}
