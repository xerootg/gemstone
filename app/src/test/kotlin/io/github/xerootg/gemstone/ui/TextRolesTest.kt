package io.github.xerootg.gemstone.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.activity.ComponentActivity
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.text.AnnotatedString
import io.github.xerootg.gemstone.automation.commands.shownLink
import io.github.xerootg.gemstone.market.spokenAsStage
import io.github.xerootg.gemstone.settings.SettingRow
import org.junit.Assert.assertTrue
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.roundToInt

/** The text roles: which lines wait, how they count, and the room a heading takes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TextRolesTest {
    @Test
    fun onlyALineMarkedAsWaitingWaits() {
        assertEquals("reading", waitingStem(waiting("reading…")))
        assertEquals("state not known: reading", waitingStem(waiting("state not known: reading…")))
        // Marked, it still reads as written wherever it is shown as plain text.
        assertEquals("reading…", waiting("reading…").toString())
        // Words that only happen to end in an ellipsis are not waiting.
        assertNull(waitingStem("reading…"))
        assertNull(waitingStem(AnnotatedString("typing…")))
        assertNull(waitingStem(shownLink("https://a.b/c")))
    }

    @Test
    fun aBusyLineHoldsBackThenGainsADotEveryStep() {
        assertEquals(listOf(15 to 0, 20 to 1, 20 to 2, 20 to 3, 20 to 0, 20 to 1), dotSteps(DotsHoldBack).take(6).toList())
        assertEquals(listOf(20 to 1, 20 to 2, 20 to 3, 20 to 0), dotSteps(0).take(4).toList())
    }

    @Test
    fun withAnimationsRemovedALineShowsAllItsDotsAndHolds() {
        assertEquals(listOf(15 to MostDots), dotSteps(DotsHoldBack, still = true).toList())
        assertEquals(listOf(0 to MostDots), dotSteps(0, still = true).toList())
    }

    @Test
    fun aLineThatOnlyEndsInAnEllipsisDrawsAsWritten() {
        val link = shownLink("https://a.b/c")
        compose {
            Column {
                GemRow("link", detail = link) {}
                Explain("listed as $link", form = true)
                Status("typing…")
            }
        }
        val heard = texts()
        assertTrue(heard.toString(), "https://a.b/…" in heard)
        assertTrue(heard.toString(), "listed as https://a.b/…" in heard)
        assertTrue(heard.toString(), "typing…" in heard)
    }

    @Test
    fun aMarkedLineCountsItsDotsAndIsHeardByItsWords() {
        compose {
            Column {
                GemRow("lock", detail = waiting("sending…")) {}
                Explain(waiting("signing in…"))
                Status(waiting("getting the picture to share…"))
            }
        }
        val heard = texts()
        for (words in listOf("sending", "signing in", "getting the picture to share")) assertTrue(heard.toString(), words in heard)
        assertTrue(heard.toString(), heard.none { it.endsWith(Waiting) || it.endsWith(".") })
    }

    @Test
    fun aBusyStatusShowsNothingWhileItHoldsBack() {
        var height = -1
        compose { Box(Modifier.onGloballyPositioned { height = it.size.height }) { Status("loading", busy = true) } }
        assertEquals(0, height)
    }

    @Test
    fun theDotsCountToThreeAndStartOver() {
        assertEquals(listOf(1, 2, 3, 0, 1), generateSequence(0, ::nextDots).drop(1).take(5).toList())
    }

    @Test
    fun aDottedLineKeepsItsWidthAsTheDotsCount() {
        for (dots in 0..MostDots) {
            val line = dotted("loading", dots)
            assertEquals("loading...", line.text)
            // Every dot past the count is laid out but unseen.
            val unseen = line.spanStyles.filter { it.item.color == Color.Transparent }.sumOf { it.end - it.start }
            assertEquals(MostDots - dots, unseen)
            val seen = line.text.length - unseen
            assertEquals("loading".length + dots, seen)
        }
    }

    @Test
    fun aLabelStartsCountingAtOnce() {
        var dots = Int.MIN_VALUE
        compose { dots = rememberCountingDots() }
        assertEquals(0, dots)
    }

    @Test
    fun aBusyButtonIsHeardAsOneButtonWithItsWordsOnce() {
        val dots = mutableStateOf(0)
        compose { GemWideButton(GemIcon.Add, busyLabel("saving", dots.value)) {} }
        fun button() = merged().single { SemanticsProperties.Role in it.config && it.config[SemanticsProperties.Role] == Role.Button }
        // Its words alone, once, with the glow's copy unheard, at every count of its dots.
        for (count in listOf(0, 1, 2, MostDots, 0)) {
            dots.value = count
            frame()
            assertEquals("$count dots", listOf("saving"), button().config.getOrElse(SemanticsProperties.Text) { emptyList() }.map { it.text })
        }
    }

    @Test
    fun aHiddenWaitingReasonIsHeardByItsWords() {
        compose { SettingRow("noise control", blocked = waiting("connecting…"), showReason = false) {} }
        val states = merged().filter { SemanticsProperties.StateDescription in it.config }.map { it.config[SemanticsProperties.StateDescription] }
        assertEquals(listOf("connecting"), states)
    }

    @Test
    fun anInstallStepWaitingIsHeardByItsWordsAlone() {
        val line = waiting("checking the download…")
        compose { Status(line, Modifier.spokenAsStage(line)) }
        val heard = texts()
        assertTrue(heard.toString(), heard.none { "check" in it })
        val described = merged().flatMap { it.config.getOrElse(SemanticsProperties.ContentDescription) { emptyList() } }
        assertEquals(listOf("checking the download"), described)
    }

    @Test
    fun aHeadingHangsInABlockThatKeepsTheSameRoomBelowItsLine() {
        val heights = mutableMapOf<String, Int>()
        var unit = 0f
        compose {
            unit = with(LocalDensity.current) { gemUnits(1f).toPx() }
            Column {
                Heading("list", Modifier.onGloballyPositioned { heights["list"] = it.size.height })
                Heading("group", Modifier.onGloballyPositioned { heights["group"] = it.size.height }, gap = GroupGap)
                Heading("toolbar", Modifier.onGloballyPositioned { heights["toolbar"] = it.size.height }, room = ToolbarGapRoom)
            }
        }
        assertEquals((38f * unit).roundToInt(), heights["list"])
        assertEquals(((GroupGap + HeadingBelow) * unit).roundToInt(), heights["group"])
        assertEquals((ToolbarGapRoom * unit).roundToInt(), heights["toolbar"])
    }

    @Test
    fun aHeadingIsHeardAsOneHeadingWithItsWords() {
        compose { Heading("your earbuds' keys") }
        fun headings(node: SemanticsNode): List<SemanticsNode> =
            (if (SemanticsProperties.Heading in node.config) listOf(node) else emptyList()) + node.children.flatMap(::headings)
        val found = headings(root().let { it.semanticsOwner.rootSemanticsNode })
        assertEquals(1, found.size)
        assertEquals(listOf("your earbuds' keys"), found.single().config.getOrElse(SemanticsProperties.Text) { emptyList() }.map { it.text })
    }

    @Test
    fun aHeadingTooLongForOneLineWrapsAndItsBlockGrows() {
        var one = 0
        var long = 0
        compose {
            Column {
                Heading("a server", Modifier.onGloballyPositioned { one = it.size.height })
                Heading("a server with a very long name that cannot fit on one line of the page at all, however small", Modifier.onGloballyPositioned { long = it.size.height })
            }
        }
        assertTrue("$long > $one", long > one)
    }

    private var controller: ActivityController<ComponentActivity>? = null

    /** Shows [content] and lets it settle. */
    private fun compose(content: @Composable () -> Unit) {
        controller?.pause()?.stop()?.destroy()
        val built = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller = built
        built.get().setContent(content = content)
        frame()
    }

    /** Every text a screen reader could hear on the screen, line by line. */
    private fun texts(): List<String> {
        val root = root().semanticsOwner.unmergedRootSemanticsNode
        fun walk(node: SemanticsNode): List<String> =
            node.config.getOrElse(SemanticsProperties.Text) { emptyList() }.map { it.text } + node.children.flatMap(::walk)
        return walk(root)
    }

    /** Every node a screen reader stops on, with what it merges from inside it. */
    private fun merged(): List<SemanticsNode> {
        fun walk(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::walk)
        return walk(root().semanticsOwner.rootSemanticsNode)
    }

    /** The composition's root, for its semantics. */
    private fun root(): ViewRootForTest {
        fun find(view: View): ViewRootForTest? = view as? ViewRootForTest ?: (view as? ViewGroup)?.let { group -> (0 until group.childCount).firstNotNullOfOrNull { find(group.getChildAt(it)) } }
        return find(controller!!.get().window.decorView)!!
    }

    private fun frame() {
        Snapshot.sendApplyNotifications()
        shadowOf(Looper.getMainLooper()).idle()
        val view = controller!!.get().window.decorView
        view.draw(Canvas(Bitmap.createBitmap(view.width.coerceAtLeast(1), view.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)))
        shadowOf(Looper.getMainLooper()).idle()
    }

    @After
    fun close() {
        controller?.pause()?.stop()?.destroy()
    }
}
