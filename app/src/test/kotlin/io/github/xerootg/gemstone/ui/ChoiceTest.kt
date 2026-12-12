package io.github.xerootg.gemstone.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import io.github.xerootg.gemstone.TestRecomposer
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration

/** How chosen state shows: brightness, the on/off line, and what a screen reader hears. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ChoiceTest {
    @get:Rule
    val screen = TestRecomposer()

    @Test
    fun theChosenStandsAtFullAndTheRestDimmed() {
        assertEquals(1f, chosenAlpha(true))
        assertEquals(0.6f, chosenAlpha(false))
        assertEquals(UnchosenAlpha, chosenAlpha(false))
    }

    @Test
    fun theOnOffLineSaysTheStateFirst() {
        assertEquals("on", onOffLine(true))
        assertEquals("off · suggested", onOffLine(false, "suggested"))
        // Parts left out leave no stray dots behind.
        assertEquals("on · walk, drive", onOffLine(true, null, "walk, drive"))
        // So do parts that came out empty, such as an app with no modes.
        assertEquals("off · default maps app", onOffLine(false, "default maps app", ""))
        assertEquals("on", onOffLine(true, " "))
    }

    @Test
    fun aGroupIsPlainRowsWithTheChosenOneSelected() {
        compose { ChoiceGroup(listOf(ChoiceOption(1, "password"), ChoiceOption(2, "api key")), chosen = 2) {} }
        val rows = rows()
        assertEquals(listOf("password" to false, "api key" to true), rows.map { name(it) to it.config[SemanticsProperties.Selected] })
        assertTrue(rows.all { it.config[SemanticsProperties.Role] == Role.RadioButton })
        // No row carries a check mark's state: one value of several is a selection, not a toggle.
        assertTrue(rows.none { SemanticsProperties.ToggleableState in it.config })
        assertTrue(merged().any { SemanticsProperties.SelectableGroup in it.config })
    }

    @Test
    fun aTapChoosesThatValueAndTheMarkMoves() {
        var way by mutableStateOf(false)
        compose { ChoiceGroup(listOf(ChoiceOption(false, "due today"), ChoiceOption(true, "no date")), way) { way = it } }
        rows().single { name(it) == "no date" }.config[SemanticsActions.OnClick].action!!.invoke()
        frame()
        assertEquals(true, way)
        assertEquals(listOf("due today" to false, "no date" to true), rows().map { name(it) to it.config[SemanticsProperties.Selected] })
    }

    @Test
    fun whileTheValueIsNotKnownNoneIsMarked() {
        compose { ChoiceGroup(listOf(ChoiceOption("a", "one"), ChoiceOption("b", "two")), chosen = null) {} }
        assertTrue(rows().none { SemanticsProperties.Selected in it.config })
        // Still radio buttons, so they do not change kind once the value is known.
        assertTrue(rows().all { it.config[SemanticsProperties.Role] == Role.RadioButton })
    }

    @Test
    fun aBlockedOptionStaysInPlaceGreyedAndCannotBeChosen() {
        var chosen = 0
        compose {
            ChoiceGroup(listOf(ChoiceOption(1, "password", blocked = "signs in only with a key"), ChoiceOption(2, "api key")), chosen = 2) { chosen = it }
        }
        val blocked = rows().first()
        assertEquals("password", name(blocked))
        assertTrue(SemanticsProperties.Disabled in blocked.config)
        assertTrue(SemanticsActions.OnClick !in blocked.config)
        assertEquals(0, chosen)
    }

    @Test
    fun aRowOfSeveralAtOnceIsHeardAsCheckedOrNot() {
        compose {
            GemRow("signal", checked = true, detail = onOffLine(true)) {}
            GemRow("molly", checked = false, detail = onOffLine(false)) {}
        }
        val rows = merged().filter { SemanticsProperties.ToggleableState in it.config }
        assertEquals(listOf(ToggleableState.On, ToggleableState.Off), rows.map { it.config[SemanticsProperties.ToggleableState] })
        assertTrue(rows.all { it.config[SemanticsProperties.Role] == Role.Checkbox })
    }

    @Test
    fun aSettingRowOfSeveralAtOnceIsHeardAsACheckBoxToo() {
        compose {
            SettingRow("adaptive", checked = false, detail = onOffLine(false), context = "the cycle") {}
            SettingRow("off", checked = true, detail = onOffLine(true), context = "the cycle") {}
        }
        val rows = merged().filter { SemanticsProperties.ToggleableState in it.config }
        assertTrue(rows.all { it.config[SemanticsProperties.Role] == Role.Checkbox })
        assertEquals(listOf(ToggleableState.Off, ToggleableState.On), rows.map { it.config[SemanticsProperties.ToggleableState] })
        // The context stands in for the state words, so they come first.
        assertEquals(listOf("not checked, the cycle", "checked, the cycle"), rows.map { it.config[SemanticsProperties.StateDescription] })
    }

    private fun rows(): List<SemanticsNode> = merged().filter { SemanticsProperties.Role in it.config }

    private fun name(node: SemanticsNode): String = node.config[SemanticsProperties.Text].first().text

    private var controller: ActivityController<ComponentActivity>? = null

    /** Shows [content] and lets it settle. */
    private fun compose(content: @Composable () -> Unit) {
        controller?.pause()?.stop()?.destroy()
        val built = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller = built
        built.get().setContent(screen.recomposer) { Column { content() } }
        frame()
    }

    /** Every node a screen reader stops on, with what it merges from inside it. */
    private fun merged(): List<SemanticsNode> {
        fun walk(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::walk)
        return walk(root().semanticsOwner.rootSemanticsNode)
    }

    private fun root(): ViewRootForTest {
        fun find(view: View): ViewRootForTest? = view as? ViewRootForTest ?: (view as? ViewGroup)?.let { group -> (0 until group.childCount).firstNotNullOfOrNull { find(group.getChildAt(it)) } }
        return find(controller!!.get().window.decorView)!!
    }

    private fun frame() {
        Snapshot.sendApplyNotifications()
        // A frame's worth of time, so the next frame is due.
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(17))
        val view = controller!!.get().window.decorView
        view.draw(Canvas(Bitmap.createBitmap(view.width.coerceAtLeast(1), view.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)))
        shadowOf(Looper.getMainLooper()).idle()
    }

    @After
    fun close() {
        controller?.pause()?.stop()?.destroy()
    }
}
