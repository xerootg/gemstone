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
import androidx.compose.ui.text.TextLayoutResult
import io.github.xerootg.gemstone.earbuds.CONNECTING
import io.github.xerootg.gemstone.earbuds.EarbudsAccess
import io.github.xerootg.gemstone.earbuds.LinkFailure
import io.github.xerootg.gemstone.earbuds.accessLine
import io.github.xerootg.gemstone.earbuds.failureLine
import io.github.xerootg.gemstone.media.MediaId
import io.github.xerootg.gemstone.media.Playable
import io.github.xerootg.gemstone.media.SourceTrouble
import io.github.xerootg.gemstone.media.Unratable
import io.github.xerootg.gemstone.ui.ReasonLine
import io.github.xerootg.gemstone.ui.RoundSpec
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
        val places = nowPlayingPlaces(0f, transportShown = false)
        var reach = 0f
        compose {
            reach = reasonReach(SpokenOrderLine, ReasonLineEnd - 16f)
            NowPlayingReason(SpokenOrderLine, places)
        }
        val reasonTop = painted().minOf { it.second }
        // The measured reach is where the reason is drawn, never below its marks.
        val baseline = reasonBaselineOf(places)
        assertEquals(baseline - reach, reasonTop / px(1f), 1f)
        assertTrue(baseline - reach <= reasonTop / px(1f))
        // Its last baseline a unit above shuffle and repeat's rings.
        assertEquals(places.controlsTop + (RoundSpec.Control.cellHeight - RoundSpec.Control.ring) / 2 - 1f, baseline, 0.01f)
        close()
        val next = listOf("Chapter two: quietly", "Chapter three: going gently", "Chapter four: by and by").map(::song)
        var clear = -1
        compose {
            clear = upNextClear(next.size, SpokenOrderLine, places)
            TitleBlock(song("Chapter one: the beginning"), next, rememberPlace(), Modifier.offset(gemUnits(16f), gemUnits(350f)), clear = clear, onHold = {}, onOpen = {})
        }
        assertEquals("only the last line steps aside", 2, clear)
        val upNextBottom = painted().maxOf { it.second }
        assertTrue("reason's top $reasonTop under the up-next lines' foot $upNextBottom", reasonTop > upNextBottom)
    }

    @Composable
    private fun clearFor(reason: String?) = upNextClear(3, reason, nowPlayingPlaces(0f, transportShown = false))

    @Test
    fun aOneLineReasonOrATallerScreenLeavesEveryUpNextLine() {
        var short = -1
        var none = -1
        var taller = -1
        compose {
            short = clearFor("its source keeps no ratings")
            none = clearFor(null)
            taller = upNextClear(3, SpokenOrderLine, nowPlayingPlaces(120f, transportShown = false))
        }
        assertEquals(3, short)
        assertEquals(3, none)
        assertEquals(3, taller)
    }

    /**
     * With the always-shown row, the reason stands over it rather than between it and shuffle
     * and repeat, so neither a two-line reason nor a long passed-over title reaches its rings.
     */
    @Test
    fun overTheAlwaysShownRowTheReasonKeepsClearOfItsRings() {
        val places = nowPlayingPlaces(0f, transportShown = true)
        val rowTop = places.transportTop!!
        // The tallest ring on the row is play's, centred in its cell.
        val play = RoundSpec.NowPlayingPlay
        val ringTop = rowTop + (play.cellHeight - play.ring * play.look.ringAt) / 2f
        val longTitle = passedOverLine("A Song Whose Title Goes On And On Well Past Any Line It Could Have Fitted On")
        var spokenReach = 0f
        var titleReach = 0f
        compose {
            spokenReach = reasonReach(SpokenOrderLine, ReasonLineEnd - 16f)
            titleReach = reasonReach(longTitle, ReasonLineEnd - 16f)
        }
        close()
        // The longest fixed reason takes two lines, and a title that would run on is cut to the same two.
        assertEquals(spokenReach, titleReach, 0.5f)
        for ((line, reach) in listOf(SpokenOrderLine to spokenReach, longTitle to titleReach)) {
            compose { NowPlayingReason(line, places) }
            val marks = painted()
            val unit = px(1f)
            assertTrue("'$line' is drawn", marks.isNotEmpty())
            assertTrue("'$line' ends above the row's rings", marks.maxOf { it.second } / unit < ringTop)
            assertEquals("'$line' reaches as measured", reasonBaselineOf(places) - reach, marks.minOf { it.second } / unit, 1f)
            close()
        }
    }

    /** Every reason the line can give that carries no name fits its two lines whole, never cut. */
    @Test
    fun everyFixedReasonFitsTwoLinesWhole() {
        val fixed = buildList {
            add(SpokenOrderLine)
            add(NoArtistPageLine)
            add(passedOverLine(""))
            add(CONNECTING)
            Unratable.entries.forEach { add(unratableLine(it)) }
            SourceTrouble.entries.forEach { add(notSavedLine(it)) }
            LinkFailure.entries.forEach { add(failureLine(it)) }
            listOf(28, 35).forEach { sdk -> EarbudsAccess.entries.forEach { accessLine(it, sdk)?.let(::add) } }
            add("connect the earbuds to change noise control.")
            add("put the headphones on to change noise control.")
            add("put an earbud in to change noise control.")
        }
        compose {
            Box(Modifier.width(gemUnits(ReasonLineEnd - 16f))) { fixed.forEach { ReasonLine(it, baseline = 300f) } }
        }
        fun walk(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::walk)
        val nodes = walk(root().semanticsOwner.unmergedRootSemanticsNode)
        for (line in fixed) {
            val node = nodes.first { n -> n.config.getOrElse(SemanticsProperties.Text) { emptyList() }.any { it.text == line } }
            val results = mutableListOf<TextLayoutResult>()
            node.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(results)
            val layout = results.single()
            assertTrue("'$line' fits whole", !layout.hasVisualOverflow && (0 until layout.lineCount).none(layout::isLineEllipsized))
        }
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
