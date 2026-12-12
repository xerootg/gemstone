package io.github.xerootg.gemstone

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import io.github.xerootg.gemstone.home.HomeState
import io.github.xerootg.gemstone.home.Queued
import io.github.xerootg.gemstone.motion.GemNavHost
import io.github.xerootg.gemstone.motion.GemNavigator
import io.github.xerootg.gemstone.settings.AccountScreen
import io.github.xerootg.gemstone.sources.Account
import io.github.xerootg.gemstone.ui.MenuAction
import io.github.xerootg.gemstone.ui.OverlayState
import kotlinx.coroutines.CoroutineScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
 * The Home Assistant sign-in, composed on the launcher's own navigator, keeps what was typed
 * through a press of home that brings the launcher back from another app, and the token never
 * reaches the state the activity saves. Both presses, from another app and in front, are
 * checked on the one form.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = GemApp::class, qualifiers = "w411dp-h891dp")
class HomeKeyFormTest {
    @get:Rule
    val screen = TestRecomposer()

    private val address = "https://ha.example.org"
    private val token = "eyJ-a-long-lived-token-0123456789"
    private val marker = "saved-state-marker"

    private class Root {
        lateinit var navigator: GemNavigator<Screen>
        lateinit var scope: CoroutineScope
    }

    /** Lets changes reach the screen and any page transition finish, drawing as the phone would. */
    private fun settle(controller: ActivityController<ComponentActivity>) {
        repeat(3) {
            Snapshot.sendApplyNotifications()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(700))
            // Compose measures and lays out what changed when a frame is drawn.
            val view = controller.get().window.decorView
            view.draw(Canvas(Bitmap.createBitmap(view.width.coerceAtLeast(1), view.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)))
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** Opens the sign-in on a fresh navigator and types the address and the token into it. */
    private fun signInTyped(): Pair<ActivityController<ComponentActivity>, Root> {
        val root = Root()
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val app = controller.get().application as GemApp
        controller.get().setContent(screen.recomposer) {
            val scope = rememberCoroutineScope()
            root.scope = scope
            root.navigator = remember { GemNavigator<Screen>(scope, Screen.Home) }
            // Proves the saved state below is read at all: this value is meant to be in it.
            val kept = rememberSaveable { mutableStateOf(marker) }
            Box(Modifier.fillMaxSize()) {
                GemNavHost(root.navigator) { screen ->
                    if (screen is Screen.Account) AccountScreen(app, screen.id, screen.kind) else Box(Modifier.fillMaxSize())
                }
            }
            check(kept.value == marker)
        }
        settle(controller)
        root.navigator.push(Screen.Account(null, Account.HOME_ASSISTANT))
        settle(controller)
        val (addressBox, tokenBox) = fields(controller)
        type(addressBox, address)
        type(tokenBox, token)
        settle(controller)
        return controller to root
    }

    private fun press(root: Root, wasInFront: Boolean, overlay: OverlayState = OverlayState()) {
        applyHomePress(HomeKeyPress(wasInFront), root.navigator, overlay, HomeState(), Queued.Nothing, root.scope)
    }

    /** An overlay with a menu open on it, as a long-press leaves one. */
    private fun openMenu() = OverlayState().apply { show("menu", listOf(MenuAction("entry") {})) }

    @Test
    fun theSignInKeepsWhatWasTypedComingBackFromAnotherApp() {
        val (controller, root) = signInTyped()
        try {
            // Off to another app to copy something, and the state the system may keep meanwhile.
            controller.pause().stop()
            val saved = Bundle()
            controller.saveInstanceState(saved)
            // A menu left open over the form stays open with it.
            val kept = openMenu()
            press(root, wasInFront = false, overlay = kept)
            assertNotNull("the menu over the form was closed", kept.actions)
            controller.restart().resume()
            settle(controller)

            assertTrue(root.navigator.top.screen is Screen.Account)
            val (addressBox, tokenBox) = fields(controller)
            assertEquals(address, addressBox.config[SemanticsProperties.EditableText].text)
            // The token box shows dots, one for each character kept.
            assertTrue(tokenBox.config.contains(SemanticsProperties.Password))
            assertEquals(token.length, tokenBox.config[SemanticsProperties.EditableText].text.length)

            assertTrue("the saved state was not read", holds(saved, marker))
            assertFalse("the token is in the saved state", holds(saved, token))

            // A press while the launcher is in front still goes to the menu, form or not.
            // It closes any open menu on the way.
            val inFront = openMenu()
            press(root, wasInFront = true, overlay = inFront)
            settle(controller)
            assertTrue(root.navigator.atRoot)
            assertNull("the menu stayed open going to the menu", inFront.actions)

            // On the menu with nothing queued a press does nothing else, but still closes a menu.
            val atRoot = openMenu()
            press(root, wasInFront = true, overlay = atRoot)
            settle(controller)
            assertTrue(root.navigator.atRoot)
            assertNull("the menu stayed open on the home menu", atRoot.actions)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    /** The page's text boxes, top to bottom: for Home Assistant, the address and the token. */
    private fun fields(controller: ActivityController<ComponentActivity>): Pair<SemanticsNode, SemanticsNode> {
        val root = composeRoot(controller.get().window.decorView) ?: error("no compose root")
        val boxes = ArrayList<SemanticsNode>()
        fun walk(node: SemanticsNode) {
            if (node.config.getOrNull(SemanticsActions.SetText) != null) boxes += node
            node.children.forEach(::walk)
        }
        walk(root.semanticsOwner.unmergedRootSemanticsNode)
        // A page still leaving may be in the tree too; only the arriving page takes input.
        val shown = boxes.sortedBy { it.positionInRoot.y }
        // The address and the token, then the optional home network address and home Wi-Fi names.
        assertEquals("text boxes on the page", 4, shown.size)
        return shown[0] to shown[1]
    }

    private fun composeRoot(view: View): ViewRootForTest? {
        if (view is ViewRootForTest) return view
        if (view is ViewGroup) for (i in 0 until view.childCount) composeRoot(view.getChildAt(i))?.let { return it }
        return null
    }

    private fun type(box: SemanticsNode, text: String) {
        box.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString(text))
        Snapshot.sendApplyNotifications()
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** Whether [text] appears anywhere in [value], however deeply it is nested. */
    private fun holds(value: Any?, text: String): Boolean = when (value) {
        null -> false
        is Bundle -> value.keySet().any { key -> key.contains(text) || @Suppress("DEPRECATION") holds(value.get(key), text) }
        is Map<*, *> -> value.entries.any { holds(it.key, text) || holds(it.value, text) }
        is Iterable<*> -> value.any { holds(it, text) }
        is Array<*> -> value.any { holds(it, text) }
        is android.util.SparseArray<*> -> (0 until value.size()).any { holds(value.valueAt(it), text) }
        else -> value.toString().contains(text)
    }
}
