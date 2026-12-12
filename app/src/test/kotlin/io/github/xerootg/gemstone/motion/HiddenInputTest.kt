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
 * home's menu does next to the open quick list. Keyboard focus cannot move into it either, and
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

    @Test
    fun aHiddenPartBlocksOnlyWhereItIsDrawn() {
        var below = 0
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            controller.get().setContent(screen.recomposer) {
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
                        )
                    }
                }
            }
            settle()
            val view = controller.get().window.decorView
            view.draw(Canvas(Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)))
            val w = view.width.toFloat()
            val h = view.height.toFloat()
            tap(controller, w * 0.25f, h / 2f)
            assertEquals("a tap beside the hidden part lands", 1, below)
            tap(controller, w * 0.75f, h / 2f)
            assertEquals("a tap on the hidden part is swallowed", 1, below)
        } finally {
            controller.pause().stop().destroy()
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
