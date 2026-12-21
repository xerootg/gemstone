package io.github.xerootg.gemstone.clock

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.AlarmClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.lifecycleScope
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.GemShell
import io.github.xerootg.gemstone.applyGemBars
import io.github.xerootg.gemstone.holdFirstFrameUntil
import io.github.xerootg.gemstone.motion.GemNavHost
import io.github.xerootg.gemstone.motion.GemNavigator
import io.github.xerootg.gemstone.motion.LocalBack
import io.github.xerootg.gemstone.motion.LocalFinish
import io.github.xerootg.gemstone.motion.ScreenMotion
import io.github.xerootg.gemstone.ui.OverlayState
import io.github.xerootg.gemstone.ui.PivotState
import io.github.xerootg.gemstone.ui.rememberPivotState
import kotlinx.coroutines.launch

/** The clock's pages: the twist itself, and the forms behind it. */
sealed interface ClockPage {
    /** The clock, on [section]. */
    data class Clock(val section: ClockSection = ClockSection.Alarms) : ClockPage

    /** A new alarm starting from [start], or the one on the list with [id]. */
    data class AlarmForm(val id: String? = null, val start: Alarm? = null) : ClockPage

    /** The timer's length, typed. */
    data object TimerLength : ClockPage
}

/** How each of the clock's pages moves: the twist as a twist page of the library does, and a form as a setting's page does. */
internal val ClockPage.motion: ScreenMotion
    get() = when (this) {
        is ClockPage.Clock -> ScreenMotion.SectionList
        is ClockPage.AlarmForm, ClockPage.TimerLength -> ScreenMotion.Form
    }

/** How the clock was asked to open while it was already up; a new object each time, so two alike each act. */
private class Arrival(val page: ClockPage?)

/**
 * The clock as an app of its own: its own entry in the apps list and its own place in recent
 * apps, and the screen Android opens to show the alarms or the timers. It draws in the
 * launcher's look, and back leaves it. While it is in front when an alarm or the timer starts to
 * ring, the ringing screen comes up over it.
 */
class ClockActivity : ComponentActivity() {
    private val app get() = application as GemApp

    private val arrived = mutableStateOf<Arrival?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val first = page(intent)
        if (app.prefs.ownFonts) {
            lifecycleScope.launch { app.ownFonts.load() }
            holdFirstFrameUntil { app.ownFonts.ready }
        }
        setContent { Show(first, arrived.value) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        arrived.value = Arrival(page(intent))
    }

    // The tilt follows whichever window of the launcher is in front, as the launcher's own does.
    override fun onResume() {
        super.onResume()
        app.tilt.resume(ContextCompat.getDisplayOrDefault(this))
    }

    override fun onPause() {
        app.tilt.pause()
        super.onPause()
    }

    override fun onStop() {
        app.tilt.stop()
        super.onStop()
    }

    /**
     * The page [intent] opens the clock on: one kept for it by [ClockApiActivity], a section a
     * notice or Android's alarm mark names, the section Android asks to show with SHOW_ALARMS or
     * SHOW_TIMERS, or null (its own icon) to leave it where it stood.
     */
    private fun page(intent: Intent): ClockPage? = when {
        intent.getBooleanExtra(PAGE, false) -> app.clock.takePage()
        intent.hasExtra(SECTION) -> ClockPage.Clock(ClockSection.entries[intent.getIntExtra(SECTION, 0).coerceIn(0, ClockSection.entries.lastIndex)])
        intent.action == AlarmClock.ACTION_SHOW_ALARMS -> ClockPage.Clock(ClockSection.Alarms)
        intent.action == AlarmClock.ACTION_SHOW_TIMERS -> ClockPage.Clock(ClockSection.Timer)
        else -> null
    }

    /** The clock's pages in the launcher's look, as the launcher's own screens are shown. */
    @Composable
    private fun Show(first: ClockPage?, arrived: Arrival?) {
        val scope = rememberCoroutineScope()
        val navigator = remember { GemNavigator<ClockPage>(scope, ClockPage.Clock()) { it.motion } }
        val overlay = remember { OverlayState() }
        // The twist's own state, kept here so the clock, coming back from one of its forms, can be sent to a section.
        val pivot = rememberPivotState(initialSection = (first as? ClockPage.Clock)?.section?.ordinal ?: 0) { Tabs.size }
        // Only the page asked for last is followed: one still being followed when another arrives
        // is dropped for the new one's.
        LaunchedEffect(arrived == null) { if (arrived == null) follow(navigator, pivot, first) }
        LaunchedEffect(arrived) { if (arrived != null) follow(navigator, pivot, arrived.page) }

        // In front when something starts to ring, the ringing screen comes up over the clock.
        val waiting by app.clock.waiting.collectAsState()
        val inFront = remember { mutableStateOf(false) }
        LaunchedEffect(waiting) {
            if (inFront.value && waiting?.sounding == true) startActivity(Intent(this@ClockActivity, RingActivity::class.java))
        }
        LifecycleResumeEffect(Unit) {
            inFront.value = true
            onPauseOrDispose { inFront.value = false }
        }

        val back: () -> Unit = { if (!navigator.pop()) finish() }
        BackHandler(onBack = back)
        GemShell(
            app,
            overlay,
            ::applyGemBars,
            LocalBack provides back,
            LocalFinish provides { navigator.finish() },
        ) {
            GemNavHost(navigator) { page -> ClockPageContent(page, app, pivot) { navigator.push(it) } }
        }
    }

    companion object {
        /** Says the clock opens on the page kept for it; see [Clock.takePage]. */
        const val PAGE = "page"

        /** The section to open on, as [ClockSection]'s place: sent by a notice and by Android's own alarm mark. */
        const val SECTION = "section"

        /** What a tap on the alarm mark Android shows for a time the clock asked for opens: the clock on [section]. */
        fun opening(context: Context, section: ClockSection): PendingIntent = PendingIntent.getActivity(
            context, section.ordinal,
            Intent(context, ClockActivity::class.java).putExtra(SECTION, section.ordinal),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}

/** One of the clock's pages, in the launcher's look. */
@Composable
internal fun ClockPageContent(page: ClockPage, app: GemApp, pivot: PivotState, open: (ClockPage) -> Unit) {
    when (page) {
        is ClockPage.Clock -> ClockScreen(app, pivot, open)
        is ClockPage.AlarmForm -> AlarmFormScreen(app, page.id, page.start)
        ClockPage.TimerLength -> TimerLengthScreen(app)
    }
}

/** Puts the clock where [page] asks: on a section of its twist, or on a form over it. */
private suspend fun follow(navigator: GemNavigator<ClockPage>, pivot: PivotState, page: ClockPage?) {
    when (page) {
        null -> Unit
        is ClockPage.Clock -> {
            navigator.popToRoot()
            pivot.scrollTo(page.section.ordinal)
        }
        else -> {
            // A form already open gives way to this one, rather than standing under it.
            if (navigator.top.screen !is ClockPage.Clock) navigator.popToRoot()
            navigator.push(page)
        }
    }
}
