package io.github.xerootg.zunelauncher.earbuds

import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import io.github.xerootg.zunelauncher.ui.LocalPalette
import io.github.xerootg.zunelauncher.ui.ZuneRow
import io.github.xerootg.zunelauncher.ui.ZuneType
import io.github.xerootg.zunelauncher.ui.tight

/**
 * The quick list's row for the connected set: its name, and each part's battery in plain form,
 * a part with no reading named alone and dimmed. The quick list shows it only while a set is
 * connected.
 */
@Composable
fun EarbudsQuickRow(earbuds: Earbuds, onClick: () -> Unit) {
    val broadcast by earbuds.broadcast.collectAsState()
    val model by earbuds.model.collectAsState()
    ZuneRow(title = earbudsName(model), detail = batteriesLine(partLines(model, broadcast), LocalPalette.current.faint), onClick = onClick)
}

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
    val connected by earbuds.connected.collectAsState()
    val broadcast by earbuds.broadcast.collectAsState()
    val lowest = lowestBud(broadcast)?.takeIf { connected } ?: return
    BasicText(
        "$lowest%",
        modifier.semantics { contentDescription = "earbuds at $lowest percent" },
        style = ZuneType.UpNext.tight().copy(color = LocalPalette.current.text, textAlign = TextAlign.End),
        maxLines = 1,
        // Steps down for a large system font rather than running out of the strip.
        autoSize = TextAutoSize.StepBased(minFontSize = ZuneType.Tiny.fontSize, maxFontSize = ZuneType.UpNext.fontSize),
    )
}
