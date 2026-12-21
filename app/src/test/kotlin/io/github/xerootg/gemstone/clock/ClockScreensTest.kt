package io.github.xerootg.gemstone.clock

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.provider.AlarmClock
import android.text.format.DateFormat
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.AnnotatedString
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.GemShell
import io.github.xerootg.gemstone.TestRecomposer
import io.github.xerootg.gemstone.motion.GemNavHost
import io.github.xerootg.gemstone.motion.GemNavigator
import io.github.xerootg.gemstone.motion.LocalBack
import io.github.xerootg.gemstone.motion.LocalFinish
import io.github.xerootg.gemstone.ui.OverlayState
import io.github.xerootg.gemstone.ui.PivotState
import io.github.xerootg.gemstone.ui.rememberPivotState
import io.github.xerootg.gemstone.ui.settleScreen
import org.junit.After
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
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import java.time.Duration
import java.util.Locale

/**
 * The clock's pages composed for real, as its own activity shows them: what each section lists,
 * what a tap does there, and that the ringing screen and the clock's own activities draw.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = GemApp::class, qualifiers = "w411dp-h891dp")
class ClockScreensTest {
    @get:Rule
    val screen = TestRecomposer()

    private class Shown {
        lateinit var navigator: GemNavigator<ClockPage>
        lateinit var pivot: PivotState
    }

    private var controller: ActivityController<ComponentActivity>? = null

    private val context: Context = RuntimeEnvironment.getApplication()

    private val app get() = context.applicationContext as GemApp

    private fun time(minuteOfDay: Int) = AlarmRules.clock(minuteOfDay, DateFormat.is24HourFormat(context), Locale.getDefault())

    /** The clock's pages in the shell, as the clock's own activity shows them. */
    private fun compose(): Triple<ActivityController<ComponentActivity>, GemApp, Shown> {
        controller?.pause()?.stop()?.destroy()
        val built = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller = built
        val shown = Shown()
        built.get().setContent(screen.recomposer) {
            val scope = rememberCoroutineScope()
            val navigator = remember { GemNavigator<ClockPage>(scope, ClockPage.Clock()) { it.motion } }
            val overlay = remember { OverlayState() }
            val pivot = rememberPivotState { Tabs.size }
            shown.navigator = navigator
            shown.pivot = pivot
            val back: () -> Unit = { navigator.pop() }
            Box(Modifier.fillMaxSize()) {
                GemShell(
                    app,
                    overlay,
                    { _, _ -> },
                    LocalBack provides back,
                    LocalFinish provides { navigator.finish() },
                ) {
                    GemNavHost(navigator) { page -> ClockPageContent(page, app, pivot) { navigator.push(it) } }
                }
            }
        }
        settleScreen(built)
        return Triple(built, app, shown)
    }

    /** The ringing screen in the shell, for what is waiting now. */
    private fun ringScreen(): ActivityController<ComponentActivity> {
        controller?.pause()?.stop()?.destroy()
        val built = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller = built
        built.get().setContent(screen.recomposer) {
            GemShell(app, remember { OverlayState() }, { _, _ -> }, LocalBack provides {}, LocalFinish provides {}) {
                val waiting by app.clock.waiting.collectAsState()
                RingScreen(app.clock, waiting)
            }
        }
        settleScreen(built)
        return built
    }

    private fun move(controller: ActivityController<ComponentActivity>, shown: Shown, section: ClockSection) {
        screen.launch { shown.pivot.scrollTo(section.ordinal) }
        settleScreen(controller)
    }

    private fun open(controller: ActivityController<ComponentActivity>, shown: Shown, page: ClockPage) {
        screen.launch { shown.navigator.push(page) }
        settleScreen(controller)
    }

    /** Every node a screen reader stops on, in reading order. */
    private fun <T : Activity> nodes(controller: ActivityController<T>): List<SemanticsNode> {
        fun walk(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::walk)
        fun find(view: View): ViewRootForTest? = view as? ViewRootForTest ?: (view as? ViewGroup)?.let { group -> (0 until group.childCount).firstNotNullOfOrNull { find(group.getChildAt(it)) } }
        return walk(find(controller.get().window.decorView)!!.semanticsOwner.rootSemanticsNode)
    }

    /**
     * The controls on the screen. A twist keeps the pages either side composed, off the screen,
     * and they hold controls of their own with the same names.
     */
    private fun <T : Activity> controls(controller: ActivityController<T>): List<SemanticsNode> {
        val width = controller.get().window.decorView.width.toFloat()
        return nodes(controller).filter { SemanticsActions.OnClick in it.config && it.boundsInRoot.left >= 0f && it.boundsInRoot.left < width }
    }

    /** What a node says in words, as a screen reader reads it. */
    private fun SemanticsNode.words(): String = lines(config.getOrNull(SemanticsProperties.Text))

    /** What a node is described as, where its words would read badly aloud. */
    private fun SemanticsNode.said(): String = config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString("").orEmpty()

    private fun lines(lines: List<AnnotatedString>?): String = lines?.joinToString("") { it.text }.orEmpty()

    /** The row or wide button whose words begin with [words]: one control to a screen reader. */
    private fun <T : Activity> control(controller: ActivityController<T>, words: String): SemanticsNode =
        controls(controller).single { it.words().startsWith(words) }

    /** The toolbar button a screen reader knows as [description]. */
    private fun <T : Activity> button(controller: ActivityController<T>, description: String): SemanticsNode =
        controls(controller).single { it.said() == description }

    private fun tap(controller: ActivityController<ComponentActivity>, node: SemanticsNode) {
        node.config[SemanticsActions.OnClick].action!!.invoke()
        settleScreen(controller)
    }

    private fun type(controller: ActivityController<ComponentActivity>, box: Int, text: String) {
        nodes(controller).filter { SemanticsActions.SetText in it.config }[box].config[SemanticsActions.SetText].action!!.invoke(AnnotatedString(text))
        settleScreen(controller)
    }

    /** Scrolls the page's list down by [by] pixels; far past its end, to its end, where a long form keeps its save button. */
    private fun scroll(controller: ActivityController<ComponentActivity>, by: Float) {
        val list = nodes(controller).filter { SemanticsActions.ScrollBy in it.config }.maxBy { it.boundsInRoot.height }
        list.config[SemanticsActions.ScrollBy].action?.invoke(0f, by)
        settleScreen(controller)
    }

    /** Lets a screen of the clock's own activities (which keep a recomposer of their own) come to rest and draw. */
    private fun <T : Activity> settle(controller: ActivityController<T>) {
        repeat(3) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600))
            val view = controller.get().window.decorView
            view.draw(Canvas(Bitmap.createBitmap(view.width.coerceAtLeast(1), view.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)))
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** The name of the twist's tab that is selected: where the clock was opened. */
    private fun <T : Activity> selectedTab(controller: ActivityController<T>): String = nodes(controller)
        .single { it.config.getOrNull(SemanticsProperties.Role) == Role.Tab && it.config.getOrNull(SemanticsProperties.Selected) == true }
        .words()

    @After
    fun done() {
        controller?.pause()?.stop()?.destroy()
    }

    @Test
    fun withNoAlarmsTheSectionSaysSo() {
        val (controller, _, _) = compose()
        assertTrue(nodes(controller).any { it.words() == "no alarms yet" })
        assertFalse(nodes(controller).any { it.words().startsWith("next:") })
    }

    @Test
    fun theAlarmsSectionListsTheAlarmsAndATapSwitchesOneOnOrOff() {
        val (controller, app, _) = compose()
        app.clock.save(Alarm("a", 450, setOf(1, 2, 3, 4, 5), name = "wake up"))
        app.clock.save(Alarm("b", 600, on = false))
        settleScreen(controller)

        val on = control(controller, time(450))
        assertTrue(on.words(), on.words().contains("on · weekdays · wake up"))
        assertEquals(ToggleableState.On, on.config[SemanticsProperties.ToggleableState])
        val off = control(controller, time(600))
        assertTrue(off.words(), off.words().contains("off · once"))
        assertEquals(ToggleableState.Off, off.config[SemanticsProperties.ToggleableState])
        // The strip names what is due next.
        assertTrue(nodes(controller).any { it.words().startsWith("next: ${time(450)}") })

        tap(controller, on)
        assertEquals(false, app.clock.alarm("a")?.on)
        val switched = control(controller, time(450))
        assertTrue(switched.words(), switched.words().contains("off · weekdays · wake up"))
        assertEquals(ToggleableState.Off, switched.config[SemanticsProperties.ToggleableState])
    }

    @Test
    fun aRingingAlarmOffersSnoozeAndDismissAndTheStripSaysSo() {
        val (controller, app, _) = compose()
        app.clock.save(Alarm("a", 450, name = "wake up"))
        app.clock.store.waiting(Waiting("a", System.currentTimeMillis()))
        settleScreen(controller)
        assertTrue(nodes(controller).any { it.words() == "ringing" })
        assertTrue(control(controller, time(450)).words().contains("ringing · wake up"))

        tap(controller, button(controller, "snooze for 10 minutes"))
        assertEquals(false, app.clock.waiting.value?.sounding)
        assertTrue(nodes(controller).any { it.words().startsWith("rings again at ") })
        // Asleep after a snooze, it can still be dismissed, but not snoozed again.
        assertFalse(nodes(controller).any { it.said().startsWith("snooze") })
        button(controller, "dismiss")

        app.clock.store.waiting(Waiting("a", System.currentTimeMillis()))
        settleScreen(controller)
        tap(controller, button(controller, "dismiss"))
        assertNull(app.clock.waiting.value)
        assertFalse(nodes(controller).any { it.said() == "dismiss" })
    }

    @Test
    fun theTimerShowsItsLengthTakesAReadyMadeOneAndRuns() {
        val (controller, app, shown) = compose()
        move(controller, shown, ClockSection.Timer)
        assertTrue(nodes(controller).any { it.said() == "5 minutes" })

        tap(controller, control(controller, "10 minutes"))
        assertEquals(600_000L, app.clock.timer.value.lengthMs)
        assertTrue(nodes(controller).any { it.said() == "10 minutes" })

        tap(controller, button(controller, "start"))
        assertNotNull(app.clock.timer.value.endsAt)
        // Running, its end is named under the strip, and it can be held or cancelled.
        assertTrue(nodes(controller).any { it.words().startsWith("ends at ") })
        tap(controller, button(controller, "hold"))
        assertNotNull(app.clock.timer.value.leftMs)
        assertTrue(nodes(controller).any { it.words() == "held" })
        tap(controller, button(controller, "cancel"))
        assertNull(app.clock.timer.value.leftMs)
        assertNull(app.clock.timer.value.endsAt)
    }

    @Test
    fun aTimerThatHasRungIsDismissedFromItsSection() {
        val (controller, app, shown) = compose()
        app.clock.store.waiting(Waiting(null, System.currentTimeMillis()))
        move(controller, shown, ClockSection.Timer)
        assertTrue(nodes(controller).any { it.said() == "0 seconds" })
        assertTrue(nodes(controller).any { it.words() == "time is up" })
        tap(controller, button(controller, "dismiss"))
        assertNull(app.clock.waiting.value)
    }

    @Test
    fun theStopwatchRunsTakesLapsAndResets() {
        val (controller, app, shown) = compose()
        move(controller, shown, ClockSection.Stopwatch)
        assertTrue(nodes(controller).any { it.said() == "0 seconds" })
        assertFalse(app.clock.stopwatch.value.running)

        tap(controller, button(controller, "start"))
        assertTrue(app.clock.stopwatch.value.running)
        tap(controller, button(controller, "lap"))
        assertEquals(1, app.clock.stopwatch.value.laps.size)
        assertTrue(nodes(controller).any { it.words().startsWith("lap 1") })
        tap(controller, button(controller, "stop"))
        assertFalse(app.clock.stopwatch.value.running)
        tap(controller, button(controller, "reset"))
        assertEquals(Stopwatch(), app.clock.stopwatch.value)
    }

    @Test
    fun theAlarmFormSavesWhatIsTyped() {
        val (controller, app, shown) = compose()
        val draft = app.clock.draft()
        open(controller, shown, ClockPage.AlarmForm(start = draft))
        // The header is the time the form opens with.
        assertTrue(nodes(controller).any { it.words() == time(draft.minuteOfDay) })

        type(controller, 0, "8")
        type(controller, 1, "15")
        // In the half of the day the form opened with, as the am or pm rows were left alone.
        val afternoon = AlarmRules.twelveHour(draft.minuteOfDay).second
        val saved = AlarmRules.typed("8", "15", afternoon, DateFormat.is24HourFormat(context))!!
        assertTrue(nodes(controller).any { it.words() == time(saved) })
        // The rest of the form (its days, its name, its sound) is below the fold of the list.
        assertTrue(nodes(controller).any { it.words() == "weekdays" })
        scroll(controller, 10_000f)
        tap(controller, control(controller, "save"))
        assertEquals(Alarm(draft.id, saved), app.clock.alarms.value.single())
        // Back at the clock, the new alarm is listed.
        assertTrue(nodes(controller).any { it.words().startsWith(time(saved)) })
    }

    @Test
    fun theDaysOneByOneShowForCertainDaysAndGoAgainForAReadyMadeSet() {
        val (controller, app, shown) = compose()
        open(controller, shown, ClockPage.AlarmForm(start = app.clock.draft()))
        val first = AlarmRules.dayName(AlarmRules.week(Locale.getDefault()).first(), Locale.getDefault())
        // Only the ready-made sets, to begin with.
        assertTrue(nodes(controller).any { it.words() == "once" })
        assertFalse(nodes(controller).any { it.words().startsWith(first) })
        tap(controller, control(controller, "certain days"))
        // The days one by one follow under the sets, the week's first day among them.
        scroll(controller, 500f)
        assertTrue(nodes(controller).any { it.words().startsWith(first) })
        assertTrue(nodes(controller).any { it.words() == "certain days" })
        // A ready-made set takes their place again.
        tap(controller, control(controller, "weekdays"))
        assertFalse(nodes(controller).any { it.words().startsWith(first) })
        assertTrue(nodes(controller).any { it.words() == "weekdays" })
    }

    @Test
    fun anAlarmAsleepBehindTheTimerIsNamedOnTheAlarms() {
        val (controller, app, _) = compose()
        val now = System.currentTimeMillis()
        app.clock.save(Alarm("a", 450, name = "wake up"))
        app.clock.store.waiting(Waiting(null, now))
        app.clock.store.sleepers(listOf(Waiting("a", now, againAt = now + 10 * 60_000L)))
        settleScreen(controller)
        val again = time(app.clock.minuteOfDay(now + 10 * 60_000L))
        assertTrue(nodes(controller).any { it.words() == "rings again at $again" })
        assertTrue(control(controller, time(450)).words().contains("snoozed, rings again at $again · wake up"))
    }

    @Test
    fun theTimerLengthFormSavesWhatIsTyped() {
        val (controller, app, shown) = compose()
        open(controller, shown, ClockPage.TimerLength)
        type(controller, 0, "1")
        type(controller, 1, "30")
        assertTrue(nodes(controller).any { it.words() == "it runs for 1 hour 30 minutes" })
        tap(controller, control(controller, "save"))
        assertEquals(5_400_000L, app.clock.timer.value.lengthMs)
    }

    @Test
    fun theRingingScreenShowsTheAlarmAndOffersSnoozeAndDismiss() {
        app.clock.save(Alarm("a", 450, name = "wake up"))
        app.clock.store.waiting(Waiting("a", System.currentTimeMillis()))
        val controller = ringScreen()
        assertTrue(nodes(controller).any { it.words() == "wake up" })
        // The figures are spoken for, as "07:30" would read badly aloud.
        assertEquals(time(450), nodes(controller).single { it.said() == time(450) }.said())
        // No strip over the giant word: it would be heard as a way back that does nothing.
        assertFalse(nodes(controller).any { it.said() == "back" })
        tap(controller, control(controller, "dismiss"))
        assertNull(app.clock.waiting.value)
    }

    @Test
    fun theRingingScreenOffersNoSnoozeToTheTimer() {
        app.clock.store.waiting(Waiting(null, System.currentTimeMillis()))
        val controller = ringScreen()
        assertTrue(nodes(controller).any { it.words() == "time is up" })
        assertFalse(nodes(controller).any { it.words().startsWith("snooze") })
        tap(controller, control(controller, "dismiss"))
        assertNull(app.clock.waiting.value)
    }

    @Test
    fun theClocksOwnActivityOpensWhereItIsAskedAndTheRingingScreenGoesWithWhatRings() {
        app.clock.save(Alarm("a", 450))
        val shown = Robolectric.buildActivity(
            ClockActivity::class.java,
            Intent(context, ClockActivity::class.java).putExtra(ClockActivity.SECTION, ClockSection.Timer.ordinal),
        ).setup()
        settle(shown)
        assertEquals("timer", selectedTab(shown))
        shown.newIntent(Intent(context, ClockActivity::class.java).putExtra(ClockActivity.SECTION, ClockSection.Stopwatch.ordinal))
        settle(shown)
        assertEquals("stopwatch", selectedTab(shown))
        // Android's own SHOW_TIMERS and SHOW_ALARMS open the section each names.
        shown.newIntent(Intent(context, ClockActivity::class.java).setAction(AlarmClock.ACTION_SHOW_TIMERS))
        settle(shown)
        assertEquals("timer", selectedTab(shown))
        shown.newIntent(Intent(context, ClockActivity::class.java).setAction(AlarmClock.ACTION_SHOW_ALARMS))
        settle(shown)
        assertEquals("alarms", selectedTab(shown))
        // Its own icon, pressed while it is up, leaves it where it stands.
        shown.newIntent(Intent(context, ClockActivity::class.java).putExtra(ClockActivity.SECTION, ClockSection.Stopwatch.ordinal))
        settle(shown)
        shown.newIntent(Intent(context, ClockActivity::class.java))
        settle(shown)
        assertEquals("stopwatch", selectedTab(shown))
        shown.pause().stop().destroy()

        app.clock.store.waiting(Waiting("a", System.currentTimeMillis()))
        val ringing = Robolectric.buildActivity(RingActivity::class.java).setup()
        settle(ringing)
        assertFalse(ringing.get().isFinishing)
        app.clock.dismiss()
        settle(ringing)
        assertTrue(ringing.get().isFinishing)
        ringing.pause().stop().destroy()

        // With nothing ringing there is nothing for it to show.
        val none = Robolectric.buildActivity(RingActivity::class.java).setup()
        settle(none)
        assertTrue(none.get().isFinishing)
        none.pause().stop().destroy()
    }
}
