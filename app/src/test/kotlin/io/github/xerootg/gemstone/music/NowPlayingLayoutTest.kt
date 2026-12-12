package io.github.xerootg.gemstone.music

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import io.github.xerootg.gemstone.media.MediaId
import io.github.xerootg.gemstone.media.Playable
import io.github.xerootg.gemstone.ui.WrapLines
import io.github.xerootg.gemstone.ui.gemUnits
import io.github.xerootg.gemstone.ui.reasonReach
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Now playing's parts as they are drawn and touched: the artist's name takes a finger wherever a
 * line of it is drawn, and the reason over the controls keeps clear of the up-next lines.
 */
@RunWith(RobolectricTestRunner::class)
// Tall enough that the controls of a screen with no spare height are on it.
@Config(sdk = [35], application = Application::class, qualifiers = "w320dp-h700dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NowPlayingLayoutTest {
    private var controller: ActivityController<ComponentActivity>? = null

    private val twoLines = WrapLines(listOf("Florence and", "the Machine"), scrolls = false)

    @Test
    fun everyDrawnLineOfATwoLineNameTakesTheFinger() {
        val areas = artist(twoLines, firstRoom = 256f)
        val (main, above) = split(areas)
        val marks = painted()
        assertTrue("the name is drawn", marks.isNotEmpty())
        assertTrue("its first line reaches above its place, which the test is about", marks.any { (_, y) -> y < main.top })
        marks.forEach { (x, y) ->
            assertTrue("a mark at $x, $y outside the press area $main / $above", main.holds(x, y) || above!!.holds(x, y))
        }
    }

    @Test
    fun besideAShortFirstLineTheAreaAboveKeepsOffNoiseControlsColumn() {
        val room = ArtistShortEnd - 16f
        val areas = artist(WrapLines(listOf("Florence", "and the Machine"), scrolls = false), firstRoom = room)
        val (main, above) = split(areas)
        val unit = px(1f)
        assertEquals("starts with the name", main.left, above!!.left, 1f)
        assertTrue("no wider than the first line's room", above.right <= main.left + room * unit + 1f)
        painted().forEach { (x, y) -> assertTrue("a mark at $x, $y outside the press area", main.holds(x, y) || above.holds(x, y)) }
    }

    @Test
    fun aOneLineNameNeedsNoAreaAbove() {
        val areas = artist(WrapLines(listOf("Björk"), scrolls = false), firstRoom = 256f)
        assertEquals(1, areas.size)
        painted().forEach { (x, y) -> assertTrue(areas.single().holds(x, y)) }
    }

    /**
     * On a screen with no height to spare and no always-shown row, a reason of two lines reaches
     * the last up-next line, which steps aside while it shows; the lines above stay, clear of it.
     */
    @Test
    fun aTwoLineReasonTakesTheLastUpNextLinesPlaceAndStaysClearOfTheRest() {
        val controlsTop = nowPlayingPlaces(0f, transportShown = false).controlsTop
        var reach = 0f
        compose {
            reach = reasonReach(SpokenOrderLine, ReasonLineEnd - 16f)
            NowPlayingReason(SpokenOrderLine, controlsTop)
        }
        val reasonTop = painted().minOf { it.second }
        // The measured reach is where the reason is drawn, never below its marks.
        assertEquals(controlsTop + ReasonBaseline - reach, reasonTop / px(1f), 1f)
        assertTrue(controlsTop + ReasonBaseline - reach <= reasonTop / px(1f))
        close()
        val next = listOf("Chapter two: quietly", "Chapter three: going gently", "Chapter four: by and by").map(::song)
        var clear = -1
        compose {
            clear = upNextClear(next.size, SpokenOrderLine, controlsTop, blockShift = 0f)
            TitleBlock(song("Chapter one: the beginning"), next, rememberPlace(), Modifier.offset(gemUnits(16f), gemUnits(350f)), clear = clear, onHold = {}, onOpen = {})
        }
        assertEquals("only the last line steps aside", 2, clear)
        val upNextBottom = painted().maxOf { it.second }
        assertTrue("reason's top $reasonTop under the up-next lines' foot $upNextBottom", reasonTop > upNextBottom)
    }

    @Composable
    private fun clearFor(reason: String?) = upNextClear(3, reason, nowPlayingPlaces(0f, transportShown = false).controlsTop, blockShift = 0f)

    @Test
    fun aOneLineReasonOrATallerScreenLeavesEveryUpNextLine() {
        var short = -1
        var none = -1
        var taller = -1
        compose {
            short = clearFor("its source keeps no ratings")
            none = clearFor(null)
            taller = upNextClear(3, SpokenOrderLine, nowPlayingPlaces(120f, transportShown = false).controlsTop, nowPlayingPlaces(120f, transportShown = false).blockShift)
        }
        assertEquals(3, short)
        assertEquals(3, none)
        assertEquals(3, taller)
    }

    private fun song(title: String) = object : Playable {
        override val id = MediaId("local", MediaId.Kind.Track, title)
        override val title = title
        override val subtitle = "A Reader"
        override val artwork: String? = null
        override val uri = ""
        override val durationMs = 0L
        override val spoken = true
    }

    /** Composes the name at a block's place and gives back the areas that take its press. */
    private fun artist(lines: WrapLines, firstRoom: Float): List<Rect> {
        compose {
            Box(Modifier.offset(gemUnits(16f), gemUnits(200f)).width(gemUnits(256f))) {
                ArtistName(lines, lines.lines.joinToString(" "), topLines(lines.lines.size).artistBaselines.first(), firstRoom, onTap = {}, onHold = {})
            }
        }
        fun walk(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::walk)
        return walk(root().semanticsOwner.unmergedRootSemanticsNode).filter { SemanticsActions.OnLongClick in it.config }
            .sortedBy { SemanticsProperties.HideFromAccessibility in it.config }
            .map { it.boundsInRoot }
    }

    /** The area heard by a screen reader, and the one above it that only takes the finger. */
    private fun split(areas: List<Rect>): Pair<Rect, Rect?> = areas[0] to areas.getOrNull(1)

    // A pixel's middle within the area, give or take the two pixels a descender's antialiased tip
    // may hang below its line's own box.
    private fun Rect.holds(x: Int, y: Int) = x + 0.5f in left - 2f..right + 2f && y + 0.5f in top - 2f..bottom + 2f

    private fun px(units: Float): Float = controller!!.get().resources.displayMetrics.density *
        controller!!.get().resources.configuration.screenWidthDp * units / 272f

    /** Every pixel drawn with a solid mark, not just a shadow's edge, as x and y. */
    private fun painted(): List<Pair<Int, Int>> {
        val view = controller!!.get().window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        composeView(view)!!.draw(Canvas(bitmap))
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return pixels.indices.filter { (pixels[it] ushr 24) > 0x40 }.map { it % bitmap.width to it / bitmap.width }
    }

    private fun composeView(view: View): View? = when (view) {
        is ViewRootForTest -> view
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { composeView(view.getChildAt(it)) }
        else -> null
    }

    private fun root(): ViewRootForTest = composeView(controller!!.get().window.decorView) as ViewRootForTest

    private fun compose(content: @Composable () -> Unit) {
        val built = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller = built
        built.get().setContent(content = content)
        Snapshot.sendApplyNotifications()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @After
    fun close() {
        controller?.pause()?.stop()?.destroy()
        controller = null
    }
}
