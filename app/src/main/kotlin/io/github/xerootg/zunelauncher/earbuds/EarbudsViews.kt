package io.github.xerootg.zunelauncher.earbuds

import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.em
import io.github.xerootg.zunelauncher.ui.LocalPalette
import io.github.xerootg.zunelauncher.ui.ZuneRow
import io.github.xerootg.zunelauncher.ui.ZuneType
import io.github.xerootg.zunelauncher.ui.baselineAt
import io.github.xerootg.zunelauncher.ui.onCanvas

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
