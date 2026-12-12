package io.github.xerootg.gemstone.ui

import android.app.Application
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import io.github.xerootg.gemstone.TestRecomposer
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/**
 * A round button on a layer at the back is touch only: keyboard focus passes it by, as a screen
 * reader does, while the same button in front can be focused.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp")
class RoundButtonBackTest {
    @get:Rule
    val screen = TestRecomposer()

    private fun settle() {
        repeat(3) {
            Snapshot.sendApplyNotifications()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    // Whether focus moving on from a box before the button leaves that box.
    private fun focusLeavesTheBoxBefore(backTap: (() -> Unit)?): Boolean {
        var focusManager: FocusManager? = null
        val before = FocusRequester()
        var beforeFocused = false
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            controller.get().setContent(screen.recomposer) {
                focusManager = LocalFocusManager.current
                Column {
                    Box(Modifier.size(40.dp).focusRequester(before).onFocusChanged { beforeFocused = it.isFocused }.focusable())
                    RoundButton(GemIcon.Play, RoundSpec.Strip, description = "play", backTap = backTap) {}
                }
            }
            settle()
            before.requestFocus()
            settle()
            assertTrue("the box before the button takes focus", beforeFocused)
            focusManager!!.moveFocus(FocusDirection.Next)
            settle()
            return !beforeFocused
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun theButtonInFrontTakesKeyboardFocus() {
        assertTrue("focus moves on to the button", focusLeavesTheBoxBefore(backTap = null))
    }

    @Test
    fun theButtonAtTheBackTakesNoKeyboardFocus() {
        assertFalse("focus passes the button at the back by", focusLeavesTheBoxBefore(backTap = {}))
    }
}
