package io.github.xerootg.gemstone.motion

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.unit.IntSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import io.github.xerootg.gemstone.TestRecomposer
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
 * A part waiting hidden on a return takes no taps where it is drawn, and leaves taps on what lies
 * beside it alone, even when it sits over that in layout and steps aside by its own movement, as
 * home's menu does next to the open quick list. What counts is what it draws, not its box: a
 * blank stretch of its box lets taps through, and what it draws past its box is still blocked. Keyboard focus cannot move into it either, and
 * lets go of it when it turns hidden.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp")
class HiddenInputTest {
    @get:Rule
    val screen = TestRecomposer()

    private fun returning(waiting: () -> Boolean = { true }) = TransitionScope(
        Phase.EnterBack,
        { 0.1f },
        phaseMillis = 300,
        runProgress = { 0.1f },
        runMillis = 600,
        waiting = waiting,
    )

    private val moves = Moves(enterBack = Move(Away(opacity = 0.4f)))

    private fun settle() {
        repeat(3) {
            Snapshot.sendApplyNotifications()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun tap(controller: ActivityController<ComponentActivity>, x: Float, y: Float) {
        val view = controller.get().window.decorView
        val now = SystemClock.uptimeMillis()
        view.dispatchTouchEvent(MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0))
        view.dispatchTouchEvent(MotionEvent.obtain(now, now + 50, MotionEvent.ACTION_UP, x, y, 0))
        settle()
    }

    // Composes [content] on a fresh screen, draws it once, runs [check] with the screen's size,
    // and closes the screen.
    private fun onScreen(content: @androidx.compose.runtime.Composable () -> Unit, check: (ActivityController<ComponentActivity>, Float, Float) -> Unit) {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            controller.get().setContent(screen.recomposer) { content() }
            settle()
            val view = controller.get().window.decorView
            view.draw(Canvas(Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)))
            check(controller, view.width.toFloat(), view.height.toFloat())
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun aHiddenPartBlocksOnlyWhereItIsDrawn() {
        var below = 0
        var own = 0
        onScreen({
            CompositionLocalProvider(LocalTransition provides returning()) {
                Box(Modifier.fillMaxSize()) {
                    // What stays usable beside the hidden part, under it in layout.
                    Box(Modifier.fillMaxSize().clickable { below++ })
                    // Laid out over the whole screen, drawn on its right half only.
                    Box(
                        Modifier.fillMaxSize().gemMotion(
                            moves,
                            inner = Modifier.graphicsLayer {
                                transformOrigin = TransformOrigin(1f, 0.5f)
                                scaleX = 0.5f
                                scaleY = 0.5f
                            },
                        ),
                    ) {
                        Box(Modifier.fillMaxSize().clickable { own++ })
                    }
                }
            }
        }) { controller, w, h ->
            tap(controller, w * 0.25f, h / 2f)
            assertEquals("a tap beside the hidden part lands", 1, below)
            tap(controller, w * 0.75f, h / 2f)
            assertEquals("a tap on the hidden part is swallowed", 1, below)
            assertEquals("the hidden part acts on nothing", 0, own)
        }
    }

    @Test
    fun aHiddenPartsBlankBoxLetsTouchesThrough() {
        // A button laid out in a screen-sized layer, as home's play button is: only the button
        // is drawn, so only the button's touches are swallowed.
        var below = 0
        var own = 0
        onScreen({
            CompositionLocalProvider(LocalTransition provides returning()) {
                Box(Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxSize().clickable { below++ })
                    Box(Modifier.fillMaxSize().gemMotion(moves)) {
                        Box(Modifier.size(80.dp).clickable { own++ })
                    }
                }
            }
        }) { controller, w, h ->
            tap(controller, w / 2f, h / 2f)
            assertEquals("a tap on the hidden part's blank box lands beneath it", 1, below)
            tap(controller, 10f, 10f)
            assertEquals("a tap on the hidden button is swallowed", 1, below)
            assertEquals("the hidden button does nothing", 0, own)
        }
    }

    @Test
    fun aHiddenPartBlocksWhatItDrawsPastItsBox() {
        // A scrolling window that runs past its node, as home's menu does once shrunk.
        var below = 0
        var own = 0
        onScreen({
            CompositionLocalProvider(LocalTransition provides returning()) {
                Box(Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxSize().clickable { below++ })
                    Box(Modifier.size(80.dp).gemMotion(moves)) {
                        Box(Modifier.offset(y = 200.dp).size(80.dp).clickable { own++ })
                    }
                }
            }
        }) { controller, _, _ ->
            val px = controller.get().resources.displayMetrics.density
            tap(controller, 40f * px, 240f * px)
            assertEquals("a tap on what the hidden part draws past its box is swallowed", 0, below)
            assertEquals("the hidden part acts on nothing", 0, own)
            tap(controller, 40f * px, 400f * px)
            assertEquals("a tap clear of it lands", 1, below)
        }
    }

    @Test
    fun aShownPartTakesItsOwnTouches() {
        var below = 0
        var own = 0
        onScreen({
            CompositionLocalProvider(LocalTransition provides returning { false }) {
                Box(Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxSize().clickable { below++ })
                    Box(Modifier.fillMaxSize().gemMotion(moves)) {
                        Box(Modifier.size(80.dp).clickable { own++ })
                    }
                }
            }
        }) { controller, w, h ->
            tap(controller, 10f, 10f)
            assertEquals("the shown button takes its tap", 1, own)
            tap(controller, w / 2f, h / 2f)
            assertEquals("a tap on the shown part's blank box lands beneath it", 1, below)
        }
    }

    @Test
    fun theBlockLeavesLayoutAlone() {
        // Size, place, intrinsic width and baseline are the same with the block as without, under
        // a fixed size (which the empty step must not centre) and with room to spare.
        class Seen(var size: IntSize = IntSize.Zero, var at: Offset = Offset.Zero, var baseline: Int = 0, var intrinsic: Int = 0)
        val plain = listOf(Seen(), Seen())
        val blocked = listOf(Seen(), Seen())
        @androidx.compose.runtime.Composable
        fun Probe(seen: Seen, outer: Modifier, block: Boolean) {
            Layout(
                content = {
                    Box(outer.then(if (block) Modifier.ignoreInputWhereDrawn { true } else Modifier).onGloballyPositioned {
                        seen.size = it.size
                        seen.at = it.positionInParent()
                    }) {
                        BasicText("baseline", Modifier.padding(top = 13.dp))
                    }
                },
            ) { measurables, constraints ->
                seen.intrinsic = measurables[0].maxIntrinsicWidth(constraints.maxHeight)
                val p = measurables[0].measure(constraints.copy(minWidth = 0, minHeight = 0))
                seen.baseline = p[FirstBaseline]
                layout(constraints.maxWidth, constraints.maxHeight) { p.place(7, 11) }
            }
        }
        onScreen({
            Column {
                Box(Modifier.size(150.dp)) { Probe(plain[0], Modifier.size(120.dp, 90.dp), false) }
                Box(Modifier.size(150.dp)) { Probe(blocked[0], Modifier.size(120.dp, 90.dp), true) }
                Box(Modifier.size(150.dp)) { Probe(plain[1], Modifier, false) }
                Box(Modifier.size(150.dp)) { Probe(blocked[1], Modifier, true) }
            }
        }) { _, _, _ ->
            for (i in 0..1) {
                assertEquals("size", plain[i].size, blocked[i].size)
                assertEquals("place across", plain[i].at.x, blocked[i].at.x, 0.01f)
                assertEquals("place down", plain[i].at.y, blocked[i].at.y, 0.01f)
                assertEquals("baseline", plain[i].baseline, blocked[i].baseline)
                assertEquals("intrinsic width", plain[i].intrinsic, blocked[i].intrinsic)
                assertTrue("a real baseline", plain[i].baseline > 0)
            }
        }
    }

    @Test
    fun focusCannotMoveIntoAHiddenPart() {
        var focusManager: FocusManager? = null
        val outside = FocusRequester()
        var insideFocused = false
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            controller.get().setContent(screen.recomposer) {
                focusManager = LocalFocusManager.current
                CompositionLocalProvider(LocalTransition provides returning()) {
                    Column {
                        Box(Modifier.size(40.dp).focusRequester(outside).focusable())
                        Box(Modifier.gemMotion(moves)) {
                            Box(Modifier.size(40.dp).onFocusChanged { insideFocused = it.isFocused }.focusable())
                        }
                    }
                }
            }
            settle()
            outside.requestFocus()
            settle()
            focusManager!!.moveFocus(FocusDirection.Next)
            settle()
            assertFalse("focus moved into the hidden part", insideFocused)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun focusLeavesAPartThatTurnsHidden() {
        val waiting = mutableStateOf(false)
        val inside = FocusRequester()
        var insideFocused = false
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            controller.get().setContent(screen.recomposer) {
                CompositionLocalProvider(LocalTransition provides returning { waiting.value }) {
                    Box(Modifier.gemMotion(moves)) {
                        Box(
                            Modifier.size(40.dp)
                                .focusRequester(inside)
                                .onFocusChanged { insideFocused = it.isFocused }
                                .focusable(),
                        )
                    }
                }
            }
            settle()
            inside.requestFocus()
            settle()
            assertTrue("the visible part takes focus", insideFocused)
            waiting.value = true
            settle()
            assertFalse("the hidden part still holds focus", insideFocused)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun aPageThatMustNotActSwallowsOnlyKeysThatPress() {
        for (key in listOf(Key.Enter, Key.NumPadEnter, Key.DirectionCenter, Key.Spacebar)) assertTrue(pressesSomething(key))
        // Back cancels the transition; volume and media keys belong to the phone.
        for (key in listOf(Key.Back, Key.VolumeUp, Key.VolumeDown, Key.MediaPlayPause, Key.MediaNext, Key.HeadsetHook)) assertFalse(pressesSomething(key))
    }
}
