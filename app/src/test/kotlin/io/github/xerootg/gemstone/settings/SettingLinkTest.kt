package io.github.xerootg.gemstone.settings

import android.app.Application
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import io.github.xerootg.gemstone.motion.HeroOrigin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** A link hands over its name's place only when its name is the header word of the page it opens. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class SettingLinkTest {
    /** Lays out one link, taps it, and returns what it handed its opener. */
    private fun tapped(name: String, title: String): HeroOrigin? {
        var handed: HeroOrigin? = null
        var opened = false
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            val activity = controller.get()
            activity.setContent {
                SettingLink(name, title = title) {
                    handed = it
                    opened = true
                }
            }
            shadowOf(Looper.getMainLooper()).idle()
            val root = rootOf(activity.window.decorView)!!.semanticsOwner.rootSemanticsNode
            clickable(root)!!.config[SemanticsActions.OnClick].action!!.invoke()
            shadowOf(Looper.getMainLooper()).idle()
        } finally {
            controller.pause().stop().destroy()
        }
        assertEquals(true, opened)
        return handed
    }

    private fun rootOf(view: View): ViewRootForTest? = when (view) {
        is ViewRootForTest -> view
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { rootOf(view.getChildAt(it)) }
        else -> null
    }

    private fun clickable(node: SemanticsNode): SemanticsNode? =
        if (SemanticsActions.OnClick in node.config && SemanticsProperties.Text in node.config) node
        else node.children.firstNotNullOfOrNull(::clickable)

    @Test
    fun aNameThatIsThePagesHeaderWordHandsOverItsPlace() {
        val origin = tapped("listenbrainz", title = "listenbrainz")
        assertEquals("listenbrainz", origin?.key)
        assertNotNull(origin?.bounds)
    }

    @Test
    fun aNameThatIsNotThePagesHeaderWordHandsOverNothing() {
        // The header then grows from its default place, and the name is never hidden for it.
        assertNull(tapped("listenbrainz account", title = "listenbrainz"))
    }
}
