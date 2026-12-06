package io.github.xerootg.zunelauncher.earbuds

import android.os.Build
import android.os.SystemClock
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.em
import androidx.lifecycle.compose.LifecycleStartEffect
import io.github.xerootg.zunelauncher.earbuds.capod.EarbudModel
import io.github.xerootg.zunelauncher.earbuds.capod.ListeningMode
import io.github.xerootg.zunelauncher.ui.LocalPalette
import io.github.xerootg.zunelauncher.ui.RoundButton
import io.github.xerootg.zunelauncher.ui.RoundSpec
import io.github.xerootg.zunelauncher.ui.ZuneIcon
import io.github.xerootg.zunelauncher.ui.ZuneRow
import io.github.xerootg.zunelauncher.ui.ZuneType
import io.github.xerootg.zunelauncher.ui.baselineAt
import io.github.xerootg.zunelauncher.ui.onCanvas
import io.github.xerootg.zunelauncher.ui.zuneUnits
import kotlinx.coroutines.delay

/**
 * The quick list's row for the connected set: its name, and each part's battery in plain form,
 * a part with no reading named alone and dimmed. The quick list shows it only while a set is
 * connected.
 */
@Composable
fun EarbudsQuickRow(earbuds: Earbuds, onClick: () -> Unit) {
    val broadcast by earbuds.broadcast.collectAsState()
    val model by earbuds.model.collectAsState()
    val name = earbudsName(model)
    val parts = partLines(model, broadcast)
    ZuneRow(
        title = name,
        // Spoken in full, since a dimmed part says nothing to a screen reader.
        modifier = Modifier.semantics { contentDescription = "$name, ${spokenBatteries(parts)}" },
        detail = batteriesLine(parts, LocalPalette.current.faint),
        onClick = onClick,
    )
}

/** "left 80 percent, right 70 percent, case, no reading". */
fun spokenBatteries(parts: List<PartLine>): String =
    parts.joinToString(", ") { part -> part.battery?.let { "${part.name} ${it.percent} percent" } ?: "${part.name}, no reading" }

/** "left 80% · right 70% · case", where a part with no reading is [absent]-coloured and has no figure. */
fun batteriesLine(parts: List<PartLine>, absent: Color): AnnotatedString = buildAnnotatedString {
    parts.forEachIndexed { index, part ->
        if (index > 0) append(" · ")
        val percent = percentText(part.battery)
        if (percent == null) withStyle(SpanStyle(color = absent)) { append(part.name) } else append("${part.name} $percent")
    }
}

/**
 * The connected set's lower bud battery, in the status strip at the top of now playing, beside
 * the play mark. Nothing while no set is connected or none has been heard.
 */
@Composable
fun EarbudsMark(earbuds: Earbuds, modifier: Modifier) {
    // Only while the set is connected right now: the minute after it disconnects is for seeing
    // its case on the quick list, and music is no longer playing through it.
    val present by earbuds.present.collectAsState()
    val broadcast by earbuds.broadcast.collectAsState()
    val lowest = lowestBud(broadcast)?.takeIf { present } ?: return
    BasicText(
        "$lowest%",
        // One node for a screen reader, the figure inside it not read a second time. Its baseline
        // sits 11 units into the 16-unit strip, so the figures are centred on the play mark beside
        // them, whatever size they step down to.
        modifier.clearAndSetSemantics { contentDescription = "earbuds at $lowest percent" }.baselineAt(11f),
        // Drawn by BasicText rather than TypeText for its step-down sizing.
        style = ZuneType.UpNext.copy(color = LocalPalette.current.text, textAlign = TextAlign.End, lineHeight = 1.em).onCanvas(),
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Clip,
        autoSize = TextAutoSize.StepBased(minFontSize = ZuneType.Tiny.fontSize.onCanvas(), maxFontSize = ZuneType.UpNext.fontSize.onCanvas()),
    )
}

/** The icon for each noise control mode. */
fun modeIcon(mode: ListeningMode): ZuneIcon = when (mode) {
    ListeningMode.Off -> ZuneIcon.NoiseOff
    ListeningMode.NoiseCancelling -> ZuneIcon.NoiseCancelling
    ListeningMode.Transparency -> ZuneIcon.NoiseTransparency
    ListeningMode.Adaptive -> ZuneIcon.NoiseAdaptive
}

// The room the control takes at the top right of now playing, in units: the button's cell at its
// right end, and to its left the line that says why it is greyed, ending a little short of the ring.
private const val ToggleRoomWidth = 172f
private const val ToggleLineWidth = 114f

/**
 * What now playing's noise control shows, or null while it shows nothing (see [noiseToggle]). It
 * holds the direct connection open while now playing is up and a set that takes noise control is
 * connected, as the set reports its mode only over it; a model known to have none never opens it.
 */
@Composable
fun rememberNoiseToggle(earbuds: Earbuds): NoiseToggle? {
    val access by earbuds.access.collectAsState()
    val present by earbuds.present.collectAsState()
    val model by earbuds.model.collectAsState()
    val link by earbuds.link.state.collectAsState()
    val takesNoise = model?.noise != EarbudModel.Noise.None
    LifecycleStartEffect(present, access, takesNoise) {
        // Lets go only of a hold this effect took, so it never spends another copy's hold.
        val held = present && access == EarbudsAccess.Granted && takesNoise
        if (held) earbuds.openLink(LinkUser.NowPlaying)
        onStopOrDispose { if (held) earbuds.closeLink(LinkUser.NowPlaying) }
    }
    return noiseToggle(present, access, model, link, Build.VERSION.SDK_INT)
}

/**
 * Now playing's noise control for [toggle] from [rememberNoiseToggle], in a room [ToggleRoomWidth]
 * by a control cell's height placed by [modifier]; it draws nothing, and takes no room or focus,
 * while [toggle] is null. A tap moves to the next mode of the set's press-and-hold cycle and shows
 * it at once; the icon then follows what the set reports, so a press on the stem shows here too.
 * While a tap waits for the set further taps are ignored, and one the set does not take goes back
 * to the mode it reports once the wait runs out.
 */
@Composable
fun EarbudsNoiseToggle(earbuds: Earbuds, toggle: NoiseToggle?, modifier: Modifier) {
    val reported = toggle?.mode
    var pending by remember { mutableStateOf<ModeTap?>(null) }
    // A tap settles when the set reports a change or the control goes; failing that, when the
    // wait runs out. Either way the set's own report is shown from then on.
    LaunchedEffect(pending, reported) {
        val tap = pending ?: return@LaunchedEffect
        if (!tap.settled(reported, SystemClock.uptimeMillis())) delay(tap.atMs + ModeTapWaitMs - SystemClock.uptimeMillis())
        pending = null
    }
    if (toggle == null) return
    val palette = LocalPalette.current
    val shown = shownMode(pending, toggle.mode, SystemClock.uptimeMillis())
    val changing = pending != null && shown != toggle.mode
    Box(modifier.size(zuneUnits(ToggleRoomWidth), zuneUnits(RoundSpec.Control.cellHeight))) {
        toggle.blocked?.let { why ->
            BasicText(
                why,
                Modifier.align(Alignment.CenterStart).size(zuneUnits(ToggleLineWidth), zuneUnits(RoundSpec.Control.cellHeight)).clearAndSetSemantics {},
                // Said by the control itself for a screen reader. Drawn by BasicText for its
                // step-down sizing, which draws no shade, so it asks for none.
                style = ZuneType.Line.copy(color = palette.text, textAlign = TextAlign.End, shadow = null).onCanvas(),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                autoSize = TextAutoSize.StepBased(minFontSize = ZuneType.Tiny.fontSize.onCanvas(), maxFontSize = ZuneType.Line.fontSize.onCanvas()),
            )
        }
        RoundButton(
            modeIcon(shown),
            RoundSpec.Control,
            Modifier.align(Alignment.CenterEnd).semantics { stateDescription = noiseToggleState(shown, changing) },
            enabled = toggle.blocked == null,
            ringAlpha = 0.6f,
            description = noiseToggleLabel(toggle),
        ) {
            tapMode(pending, toggle, SystemClock.uptimeMillis())?.let { tap ->
                if (earbuds.setMode(tap.target)) pending = tap
            }
        }
    }
}
