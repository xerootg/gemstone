package io.github.xerootg.gemstone.earbuds

import io.github.xerootg.gemstone.audiodev.PlaybackHoldLabel
import android.os.Build
import android.os.SystemClock
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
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
import io.github.xerootg.gemstone.earbuds.capod.ListeningMode
import io.github.xerootg.gemstone.ui.LocalPalette
import io.github.xerootg.gemstone.ui.RoundButton
import io.github.xerootg.gemstone.ui.RoundSpec
import io.github.xerootg.gemstone.ui.GemIcon
import io.github.xerootg.gemstone.ui.GemRow
import io.github.xerootg.gemstone.ui.GemType
import io.github.xerootg.gemstone.ui.baselineAt
import io.github.xerootg.gemstone.ui.onCanvas
import io.github.xerootg.gemstone.motion.GemMotion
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
    GemRow(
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
        style = GemType.UpNext.copy(color = LocalPalette.current.text, textAlign = TextAlign.End, lineHeight = 1.em).onCanvas(),
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Clip,
        autoSize = TextAutoSize.StepBased(minFontSize = GemType.Tiny.fontSize.onCanvas(), maxFontSize = GemType.UpNext.fontSize.onCanvas()),
    )
}

/** The icon for each noise control mode. */
fun modeIcon(mode: ListeningMode): GemIcon = when (mode) {
    ListeningMode.Off -> GemIcon.NoiseOff
    ListeningMode.NoiseCancelling -> GemIcon.NoiseCancelling
    ListeningMode.Transparency -> GemIcon.NoiseTransparency
    ListeningMode.Adaptive -> GemIcon.NoiseAdaptive
}

/** Frames now playing's noise control takes to fade in as it comes, and out as it goes. */
const val NoiseToggleFade = 8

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
    val connected = noiseSetConnected(present, access, model)
    LifecycleStartEffect(connected) {
        // Lets go only of a hold this effect took, so it never spends another copy's hold.
        if (connected) earbuds.openLink(LinkUser.NowPlaying)
        onStopOrDispose { if (connected) earbuds.closeLink(LinkUser.NowPlaying) }
    }
    return noiseToggle(present, access, model, link, Build.VERSION.SDK_INT)
}

/** Whether a set that may offer noise control is connected right now; see [noiseSetConnected]. */
@Composable
fun rememberNoiseSetConnected(earbuds: Earbuds): Boolean {
    val access by earbuds.access.collectAsState()
    val present by earbuds.present.collectAsState()
    val model by earbuds.model.collectAsState()
    return noiseSetConnected(present, access, model)
}

/**
 * Now playing's noise control for [toggle] from [rememberNoiseToggle]: a control button placed by
 * [modifier]. It fades in over [NoiseToggleFade] frames as [toggle] comes, and out over as many as
 * it goes, taking no touch while it fades out and nothing at all once gone. Greyed, it
 * says why through [NoiseToggle.blocked], which the page shows in its own reason line. A tap moves
 * to the next mode of the set's press-and-hold cycle and shows it at once; the icon then follows
 * what the set reports, so a press on the stem shows here too. While a tap waits for the set
 * further taps are ignored, and one the set does not take goes back to the mode it reports once
 * the wait runs out.
 */
@Composable
fun EarbudsNoiseToggle(
    earbuds: Earbuds,
    toggle: NoiseToggle?,
    modifier: Modifier,
    badge: String? = null,
    onHold: (() -> Unit)? = null,
    orElse: @Composable () -> Unit = {},
) {
    val reported = toggle?.mode
    var pending by remember { mutableStateOf<ModeTap?>(null) }
    // A tap settles when the set reports a change or the control goes; failing that, when the
    // wait runs out. Either way the set's own report is shown from then on.
    LaunchedEffect(pending, reported) {
        val tap = pending ?: return@LaunchedEffect
        if (!tap.settled(reported, SystemClock.uptimeMillis())) delay(tap.atMs + ModeTapWaitMs - SystemClock.uptimeMillis())
        pending = null
    }
    // The last control shown, kept while it fades out so it leaves looking as it was.
    var last by remember { mutableStateOf(toggle) }
    SideEffect { if (toggle != null) last = toggle }
    val presence by animateFloatAsState(
        if (toggle != null) 1f else 0f,
        tween(GemMotion.frames(NoiseToggleFade), easing = LinearEasing),
        label = "noise control",
    )
    val drawn = toggle ?: last?.takeIf { presence > 0f } ?: return orElse()
    val shown = shownMode(pending, drawn.mode, SystemClock.uptimeMillis())
    val changing = pending != null && shown != drawn.mode
    RoundButton(
        modeIcon(shown),
        RoundSpec.Control,
        modifier
            .graphicsLayer { alpha = presence }
            // On its way out it is neither pressed nor offered to a screen reader.
            .then(if (toggle == null) Modifier.takesEveryTouch().clearAndSetSemantics {} else Modifier)
            .semantics { stateDescription = noiseToggleState(shown, changing) },
        enabled = drawn.blocked == null,
        ringAlpha = 0.6f,
        badge = badge,
        description = noiseToggleLabel(drawn),
        onHold = onHold?.takeIf { toggle != null },
        holdLabel = PlaybackHoldLabel,
    ) {
        toggle?.let { tapMode(pending, it, SystemClock.uptimeMillis()) }?.let { tap ->
            if (earbuds.setMode(tap.target)) pending = tap
        }
    }
}

/** Takes every touch before anything inside sees it, so a control on its way out cannot be pressed. */
private fun Modifier.takesEveryTouch(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
    }
}
