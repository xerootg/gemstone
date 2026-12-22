package io.github.xerootg.gemstone.phone

import android.content.Context
import android.os.Bundle
import android.telephony.PhoneNumberUtils
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.Arrangement
import androidx.lifecycle.lifecycleScope
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.GemShell
import io.github.xerootg.gemstone.applyGemBars
import io.github.xerootg.gemstone.calendar.rememberNow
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
import io.github.xerootg.gemstone.motion.gemPress
import kotlinx.coroutines.launch

/** The call screens' canvas, in units: the who and the keys, as the ringing screen draws its own. */
private const val CallHeight = 560f

/**
 * The screens of the calls themselves: the one an incoming call opens, with answer, decline and
 * the text replies, and the one a call is held on, with its keys and its clock. Telecom binds the
 * service only while the launcher is the phone, so nothing here rings without Android saying so.
 * Back leaves a call on, as the phone's own notice carries it; on an incoming call back does
 * nothing, so a stray press cannot put it down.
 */
class CallScreen : ComponentActivity() {
    private val app get() = application as GemApp

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Read before the replies are drawn: the screens may be the first thing a cold process shows.
        app.phone.refreshTexts()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (app.prefs.ownFonts) {
            lifecycleScope.launch { app.ownFonts.load() }
            holdFirstFrameUntil { app.ownFonts.ready }
        }
        setContent {
            val on by InCallHub.call.collectAsState()
            // The call went, whoever let it go: nothing is left to show.
            LaunchedEffect(on) { if (on == null) finish() }
            BackHandler { val current = on; if (current != null && !current.incoming) finish() }
            GemShell(
                app,
                remember { OverlayState() },
                ::applyGemBars,
                LocalBack provides {},
                LocalFinish provides { finish() },
            ) {
                on?.let { CallScreenContent(app, it) }
            }
        }
    }

    override fun onDestroy() {
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        super.onDestroy()
    }
}

/** Who the call is with, as the screen says it: their name where the phone knows one, else the number. */
internal fun who(number: String, name: String?): String =
    name?.takeIf { it.isNotBlank() }
        ?: number.takeIf { it.isNotBlank() }?.let { PhoneNumberUtils.formatNumber(it, java.util.Locale.getDefault().country) ?: it }
        ?: "unknown number"

/** The two looks of a call, drawn from what [on] holds. */
@Composable
internal fun CallScreenContent(app: GemApp, on: OnCall) {
    if (on.incoming) Incoming(app, on) else OnCallScreen(app, on)
}

/** An incoming call: who it is, and the three ways to meet it. */
@Composable
private fun Incoming(app: GemApp, on: OnCall) {
    val texts by app.phone.textsAllowed.collectAsState()
    GemCanvas(CallHeight, alignment = Alignment.Center, fillHeight = true) {
        GemScreen("call", back = false) {
            Column(Modifier.fillMaxSize()) {
                Spacer(Modifier.weight(1.6f))
                GemText(who(on.number, on.name), GemType.Big)
                if (on.number.isNotBlank()) {
                    GemText("incoming", GemType.Big.copy(color = LocalPalette.current.dim), Modifier.padding(start = gemUnits(8f)))
                }
                Spacer(Modifier.height(gemUnits(24f)))
                GemWideButton(GemIcon.Phone, "answer") { InCallHub.press("answer") }
                GemWideButton(GemIcon.PhoneDown, "decline") { InCallHub.press("decline") }
                if (texts && on.number.isNotBlank()) {
                    TextReplies.ALL.forEach { reply ->
                        GemWideButton(GemIcon.Send, "reply: $reply") {
                            if (app.phone.textReply(on.number, reply)) InCallHub.press("decline")
                        }
                    }
                }
            }
        }
    }
}

/** A call on: who it is with, its clock, the keys, its keypad of tones, and the key that ends it. */
@Composable
private fun OnCallScreen(app: GemApp, on: OnCall) {
    // The clock ticks each half second while the screen is up, not once a minute with the system's.
    var tick by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            tick = System.currentTimeMillis()
            kotlinx.coroutines.delay(500)
        }
    }
    val seconds = InCallRules.seconds(on.since ?: tick, tick)
    val palette = LocalPalette.current
    GemCanvas(CallHeight, alignment = Alignment.Center, fillHeight = true) {
        GemScreen("call", back = false) {
            Column(Modifier.fillMaxSize()) {
                Spacer(Modifier.weight(1.2f))
                GemText(who(on.number, on.name), GemType.Big)
                GemText(
                    when {
                        on.held -> "held"
                        on.since == null -> "calling"
                        else -> InCallRules.clock(seconds)
                    },
                    GemType.Big.copy(color = LocalPalette.current.dim),
                    Modifier.padding(start = gemUnits(8f)),
                )
                Spacer(Modifier.height(gemUnits(24f)))
                GemWideButton(if (on.held) GemIcon.Play else GemIcon.Pause, if (on.held) "let it go on" else "hold") { InCallHub.press("hold") }
                GemWideButton(if (on.muted) GemIcon.Mic else GemIcon.Mic, if (on.muted) "unmute" else "mute") { InCallHub.press("mute") }
                GemWideButton(GemIcon.Speaker, if (on.speaker) "off the speaker" else "on the speaker") { InCallHub.press("speaker") }
                GemWideButton(GemIcon.Keypad, if (on.keypad) "put the keypad away" else "show the keypad") { InCallHub.press("keypad") }
                if (on.keypad) {
                    Tones()
                }
                // The one accent-filled key, as Windows Phone filled its own.
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = gemUnits(4f))
                        .height(gemUnits(30f))
                        .background(palette.accent)
                        .gemPress(role = Role.Button) { InCallHub.press("end") },
                    contentAlignment = Alignment.Center,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        GemText("end call", GemType.Strong.copy(color = palette.background, fontWeight = FontWeight.SemiBold))
                    }
                }
            }
        }
    }
}

/** The tones a call's keypad plays, while it is shown over the keys. */
@Composable
private fun Tones() {
    val palette = LocalPalette.current
    Column(Modifier.fillMaxWidth().padding(horizontal = gemUnits(8f))) {
        listOf(
            listOf("1" to "", "2" to "ABC", "3" to "DEF"),
            listOf("4" to "GHI", "5" to "JKL", "6" to "MNO"),
            listOf("7" to "PQRS", "8" to "TUV", "9" to "WXYZ"),
            listOf("*" to "", "0" to "+", "#" to ""),
        ).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                row.forEach { (digit, _) ->
                    Box(
                        Modifier
                            .weight(1f)
                            .height(gemUnits(24f))
                            .gemPress(highlight = palette.text, role = Role.Button) { InCallHub.tone(digit[0]) },
                        contentAlignment = Alignment.Center,
                    ) {
                        GemText(digit, GemType.Big.copy(fontWeight = FontWeight.Light))
                    }
                }
            }
        }
    }
}
