package io.github.xerootg.gemstone.clock

import android.os.Bundle
import android.text.format.DateFormat
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.lifecycleScope
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.GemShell
import io.github.xerootg.gemstone.applyGemBars
import io.github.xerootg.gemstone.holdFirstFrameUntil
import io.github.xerootg.gemstone.motion.LocalBack
import io.github.xerootg.gemstone.motion.LocalFinish
import io.github.xerootg.gemstone.ui.GemCanvas
import io.github.xerootg.gemstone.ui.GemIcon
import io.github.xerootg.gemstone.ui.GemScreen
import io.github.xerootg.gemstone.ui.GemText
import io.github.xerootg.gemstone.ui.GemType
import io.github.xerootg.gemstone.ui.GemWideButton
import io.github.xerootg.gemstone.ui.LocalPalette
import io.github.xerootg.gemstone.ui.OverlayState
import io.github.xerootg.gemstone.ui.gemUnits
import kotlinx.coroutines.launch
import java.util.Locale

/** The ringing screen's canvas, in units: the giant word, the figures, and the buttons under them. */
private const val RingHeight = 460f

/**
 * The screen of an alarm or the timer while it rings: over whatever is on the screen, a locked
 * phone included, and waking it. Back leaves it ringing, so only its buttons stop it: nothing
 * here can be dismissed by a stray press.
 */
class RingActivity : ComponentActivity() {
    private val app get() = application as GemApp

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Shown over a locked phone and waking it (as the manifest says), the screen stays on while it rings.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (app.prefs.ownFonts) {
            lifecycleScope.launch { app.ownFonts.load() }
            holdFirstFrameUntil { app.ownFonts.ready }
        }
        setContent {
            val waiting by app.clock.waiting.collectAsState()
            // Dismissed or snoozed from the notice meanwhile, or rung its course: nothing is left to show.
            LaunchedEffect(waiting) { if (waiting?.sounding != true) finish() }
            BackHandler { }
            GemShell(
                app,
                remember { OverlayState() },
                ::applyGemBars,
                // No way back lies on this screen: only its buttons end it.
                LocalBack provides {},
                LocalFinish provides { finish() },
            ) {
                RingScreen(app.clock, waiting)
            }
        }
    }

    // In front, whatever else is playing stands back, as from Android 15 Android grants the request to an app in
    // front alone. Asked only while something rings: brought back for a moment as another screen closes over a
    // ring that ended, there is nothing to hold, and a request then would never be let go.
    override fun onResume() {
        super.onResume()
        if (app.clock.waiting.value?.sounding == true) RingService.holdOtherAudio(application)
    }

    override fun onDestroy() {
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        super.onDestroy()
    }
}

/** What rings in the launcher's look: the time or "0:00" in large light figures, its name under it, then snooze and dismiss. */
@Composable
internal fun RingScreen(clock: Clock, waiting: Waiting?) {
    val context = LocalContext.current
    val is24 = remember { DateFormat.is24HourFormat(context) }
    val alarms by clock.alarms.collectAsState()
    val timer by clock.timer.collectAsState()
    val rung = waiting != null && waiting.alarmId == null
    val alarm = if (rung) null else waiting?.alarmId?.let { id -> alarms.firstOrNull { it.id == id } }
    val figures = when {
        rung -> ClockText.countdown(0L)
        else -> alarm?.let { AlarmRules.clock(it.minuteOfDay, is24, Locale.getDefault()) }.orEmpty()
    }
    // Under the figures, the name; an alarm with none is called an alarm, a timer with none says its time is up.
    val under = if (rung) timer.name.ifBlank { "time is up" } else alarm?.name.orEmpty().ifBlank { "alarm" }
    GemCanvas(RingHeight, alignment = Alignment.Center, fillHeight = true) {
        // With no back strip over the giant word: it would be heard as a way back that does nothing.
        GemScreen(if (rung) "timer" else "alarm", back = false) {
            Column(Modifier.fillMaxSize()) {
                Spacer(Modifier.weight(1f))
                BigTime(figures, figures)
                GemText(under, GemType.Big.copy(color = LocalPalette.current.dim), Modifier.padding(start = gemUnits(8f)))
                Spacer(Modifier.height(gemUnits(24f)))
                if (!rung) {
                    GemWideButton(GemIcon.JumpAhead, "snooze for ${AlarmRules.SNOOZE_MINUTES} minutes") { clock.snooze() }
                }
                GemWideButton(GemIcon.Done, "dismiss") { clock.dismiss() }
            }
        }
    }
}
