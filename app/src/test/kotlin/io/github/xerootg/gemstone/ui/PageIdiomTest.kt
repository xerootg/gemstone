package io.github.xerootg.gemstone.ui

import android.app.Application
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.math.abs

/**
 * The shared page pieces composed for real: where the identity row puts its picture and name,
 * the toolbar saying why a greyed button cannot be used, and a twist's line under its strip
 * answering a tap only when the page gives it something to do.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp")
class PageIdiomTest {
    private var unit = 0f

    /** Composes [content], lets it settle, and hands its semantics tree to [check]. */
    private fun composed(content: @Composable () -> Unit, check: (SemanticsNode) -> Unit) {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            controller.get().setContent {
                unit = with(LocalDensity.current) { gemUnits(1f).toPx() }
                Box(Modifier.fillMaxSize()) { content() }
            }
            shadowOf(Looper.getMainLooper()).idle()
            check(rootOf(controller.get().window.decorView)!!.semanticsOwner.unmergedRootSemanticsNode)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    private fun rootOf(view: View): ViewRootForTest? = when (view) {
        is ViewRootForTest -> view
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { rootOf(view.getChildAt(it)) }
        else -> null
    }

    private fun all(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::all)

    private fun SemanticsNode.text(): String = config.getOrElseNullable(SemanticsProperties.Text) { null }?.joinToString("") { it.text }.orEmpty()

    private fun SemanticsNode.said(): String = config.getOrElseNullable(SemanticsProperties.ContentDescription) { null }?.joinToString("").orEmpty()

    private fun named(root: SemanticsNode, text: String) = all(root).single { it.text() == text }

    private fun assertUnits(expected: Float, px: Float) = assertTrue("$px px is not $expected units", abs(px / unit - expected) < 0.5f)

    @Test
    fun theIdentityRowStandsThePictureAtItsCornerAndTheNameBesideIt() {
        composed({
            IdentityRow("ana", "+1 555 0100") { Box(Modifier.fillMaxSize().semantics { contentDescription = "picture" }) }
        }) { root ->
            val picture = all(root).single { it.said() == "picture" }.boundsInRoot
            assertUnits(8f, picture.left)
            assertUnits(8f, picture.top)
            assertUnits(IdentityPicture, picture.width)
            val name = named(root, "ana").boundsInRoot
            val detail = named(root, "+1 555 0100").boundsInRoot
            assertUnits(68f, name.left)
            assertEquals(name.left, detail.left)
            assertTrue(detail.top > name.top)
            assertTrue(name.left > picture.right)
        }
    }

    @Test
    fun theIdentityPageListStartsBelowTheRow() {
        assertTrue(IdentityListTop >= IdentityTop + IdentityHeight)
    }

    @Test
    fun aGreyedToolbarButtonSaysWhyAndAUsableOneSaysNothing() {
        composed({
            GemToolbar(
                listOf(
                    ToolbarAction(GemIcon.Open, "open maps", enabled = false, why = "no maps app is installed") {},
                    ToolbarAction(GemIcon.Add, "add a place", why = "never shown") {},
                ),
            )
        }) { root ->
            val texts = all(root).map { it.text() }.filter { it.isNotEmpty() }
            assertEquals(listOf("no maps app is installed"), texts)
        }
    }

    @Test
    fun toolbarReasonsComeOnceEachInOrder() {
        val reasons = toolbarReasons(
            listOf(
                ToolbarAction(GemIcon.Back, "a", enabled = false, why = "first") {},
                ToolbarAction(GemIcon.Add, "b", enabled = false) {},
                ToolbarAction(GemIcon.Forward, "c", enabled = false, why = "first") {},
                ToolbarAction(GemIcon.Open, "d", enabled = false, why = "second") {},
                ToolbarAction(GemIcon.Done, "e", why = "usable") {},
            ),
        )
        assertEquals(listOf("first", "second"), reasons)
    }

    @Test
    fun theStripLineAnswersATapOnlyWhenGivenOne() {
        var taps = 0
        composed({
            GemPivot(listOf("day", "agenda"), caption = "monday, december 7 · in 2 days", onCaption = { taps++ }, captionLabel = "go to today") {}
        }) { root ->
            val line = all(root).first { it.text() == "monday, december 7 · in 2 days" }
            val clickable = generateSequence(line) { it.parent }.first { SemanticsActions.OnClick in it.config }
            assertEquals("go to today", clickable.config[SemanticsActions.OnClick].label)
            clickable.config[SemanticsActions.OnClick].action!!.invoke()
        }
        assertEquals(1, taps)
        composed({
            GemPivot(listOf("day", "agenda"), caption = "december 7") {}
        }) { root ->
            val line = all(root).single { it.text() == "december 7" }
            assertFalse(SemanticsActions.OnClick in line.config)
            assertFalse(all(root).any { it.config.getOrElseNullable(SemanticsActions.OnClick) { null }?.label == "go to today" })
        }
    }
}
