package io.github.xerootg.zunelauncher.earbuds

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.em
import io.github.xerootg.zunelauncher.ui.LocalPalette
import io.github.xerootg.zunelauncher.ui.ZuneRow
import io.github.xerootg.zunelauncher.ui.ZuneType
import io.github.xerootg.zunelauncher.ui.tight
import io.github.xerootg.zunelauncher.ui.zuneUnits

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
    // The smallest size is set in canvas units, so even at the largest system font "100%"
    // fits the place rather than being cut.
    val floor = with(LocalDensity.current) { zuneUnits(MarkFloorUnits).toSp() }
    val max = ZuneType.UpNext.fontSize
    val min = if (floor.value < max.value) floor else max
    // Centred in its place, as the play mark beside it is in its own; one node for a screen
    // reader, the figure inside it not read a second time.
    Box(modifier.clearAndSetSemantics { contentDescription = "earbuds at $lowest percent" }, contentAlignment = Alignment.CenterEnd) {
        BasicText(
            "$lowest%",
            // The line's height follows the size the figure steps down to.
            style = ZuneType.UpNext.tight().copy(color = LocalPalette.current.text, textAlign = TextAlign.End, lineHeight = 1.em),
            maxLines = 1,
            autoSize = TextAutoSize.StepBased(minFontSize = min, maxFontSize = max),
        )
    }
}

/** The smallest the earbuds' figure is set, in canvas units: "100%" at this size fits its 22-unit place. */
private const val MarkFloorUnits = 8f
