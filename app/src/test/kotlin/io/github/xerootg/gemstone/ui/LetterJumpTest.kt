package io.github.xerootg.gemstone.ui

import android.app.Application
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import io.github.xerootg.gemstone.TestRecomposer
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import java.time.Duration

/**
 * The one rule every lettered list shares for where a letter leads ([rememberLetterJump]), driven
 * as the picker drives it: through the jump it was opened with, while the list goes on changing.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class LetterJumpTest {
    @get:Rule
    val screen = TestRecomposer()

    private fun idle(millis: Long = 100) {
        Snapshot.sendApplyNotifications()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis))
    }

    private fun names(vararg names: String, complete: Boolean = true) = lettered(names.toList(), { it }, complete) { it }

    // Composes a jump for [list], with [onSeek], keeping each row it scrolls to in [scrolled]; the
    // first jump made is returned, as the picker keeps the one it opened with.
    private fun jumpFor(
        list: androidx.compose.runtime.MutableState<Lettered<String>>,
        onSeek: (suspend (String) -> Seek)?,
        scrolled: MutableList<Int>,
    ): Pair<ActivityController<ComponentActivity>, LetterJump> {
        var first: LetterJump? = null
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller.get().setContent(screen.recomposer) {
            val jump = rememberLetterJump(list.value, onSeek) { scrolled += it }
            SideEffect { if (first == null) first = jump }
        }
        idle()
        return controller to first!!
    }

    @Test
    fun aLetterChosenAfterTheListChangedGoesToItsGroupAsItIsNow() {
        val list = mutableStateOf(names("abba", "beck", "cher"))
        val scrolled = ArrayList<Int>()
        val (controller, opened) = jumpFor(list, null, scrolled)
        try {
            // Rows are added in front of the group while the picker is open.
            list.value = names("aaron", "abba", "adam", "beck", "cher")
            idle()
            opened.go("B")
            idle()
            assertEquals(listOf(list.value.rowOf("B")), scrolled)
            assertEquals(4, scrolled.single())
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun aLetterNotReadYetIsSoughtBeforeTheListScrolls() {
        val list = mutableStateOf(names("abba", "air", complete = false))
        val scrolled = ArrayList<Int>()
        val sought = ArrayList<String>()
        val answer = CompletableDeferred<Seek>()
        val (controller, opened) = jumpFor(list, { letter ->
            sought += letter
            answer.await()
        }, scrolled)
        try {
            assertEquals("while incomplete every letter is offered", 27, opened.present.size)
            opened.go("C")
            idle()
            assertEquals(listOf("C"), sought)
            assertEquals("nothing scrolls while the letter is still being read", emptyList<Int>(), scrolled)
            // The seek reads on to the letter, and says so.
            list.value = names("abba", "air", "beck", "cher", complete = false)
            answer.complete(Seek.Found)
            idle()
            assertEquals(listOf(list.value.rowOf("C")), scrolled)
            assertEquals(5, scrolled.single())
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun aLetterSoughtAndAbsentLandsOnTheNearestGroup() {
        val list = mutableStateOf(names("abba", "air", complete = false))
        val scrolled = ArrayList<Int>()
        val (controller, opened) = jumpFor(list, { Seek.Absent }, scrolled)
        try {
            opened.go("C")
            idle()
            assertEquals(listOf(list.value.rowOf("A")), scrolled)
        } finally {
            controller.pause().stop().destroy()
        }
    }
}
