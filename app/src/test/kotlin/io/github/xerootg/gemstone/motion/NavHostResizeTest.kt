package io.github.xerootg.gemstone.motion

import android.app.Application
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.dp
import io.github.xerootg.gemstone.TestRecomposer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/**
 * The navigation host as a turned screen meets it: once the space it is given changes size, the
 * words pages were opened from have moved, so going back returns the header to the default
 * place, while a transition already on its way keeps the word it set out with.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class NavHostResizeTest {
    @get:Rule
    val screen = TestRecomposer()

    /** Frames that never come, so a transition, once started, stays running to be looked at. */
    private object Stopped : MonotonicFrameClock {
        override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R = awaitCancellation()
    }

    private val scope = CoroutineScope(Dispatchers.Unconfined + Stopped)
    private val word = Rect(10f, 200f, 90f, 230f)

    @After
    fun stop() = scope.cancel()

    private fun GemNavigator<String>.arriving() = transitionScope(running!!.to, 1080f, 1920f)
    private fun GemNavigator<String>.leaving() = transitionScope(running!!.from, 1080f, 1920f)

    /** Runs a few of the screen's frames, so a size set takes effect. */
    private fun settle() {
        Snapshot.sendApplyNotifications()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
        Snapshot.sendApplyNotifications()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** A stack of root, a, b, c, each opened from a word, shown in a host whose size the test sets. */
    private fun hosted(test: (GemNavigator<String>, setSize: (Int, Int) -> Unit) -> Unit) {
        val nav = GemNavigator(scope, "root").apply {
            push("a", HeroOrigin("to a", word))
            push("b", HeroOrigin("to b", word))
            push("c", HeroOrigin("to c", word))
        }
        val size = mutableStateOf(320 to 640)
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            controller.get().setContent(screen.recomposer) {
                val (w, h) = size.value
                Box(Modifier.size(w.dp, h.dp)) { GemNavHost(nav) { } }
            }
            settle()
            test(nav) { w, h -> size.value = w to h; settle() }
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun goingBackAtTheSameSizeReturnsIntoTheTappedWord() = hosted { nav, _ ->
        nav.pop()
        assertEquals("to c", nav.leaving().hero?.key)
        assertEquals("to c", nav.arriving().hiddenHeroKey)
    }

    @Test
    fun afterTheHostChangesSizeGoingBackReturnsToTheDefaultPlace() = hosted { nav, setSize ->
        setSize(640, 320)
        nav.pop()
        assertNull(nav.leaving().hero)
        assertNull(nav.arriving().hiddenHeroKey)
    }

    @Test
    fun aTransitionRunningWhenTheHostChangesSizeKeepsItsWord() = hosted { nav, setSize ->
        setSize(640, 320)
        assertEquals("to c", nav.arriving().hero?.key)
        assertEquals("to c", nav.leaving().hiddenHeroKey)
    }
}
