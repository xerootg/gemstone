package io.github.xerootg.gemstone.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import io.github.xerootg.gemstone.motion.HeroOrigin
import io.github.xerootg.gemstone.motion.rememberHold
import io.github.xerootg.gemstone.motion.gemHold
import io.github.xerootg.gemstone.ui.LocalPalette
import io.github.xerootg.gemstone.ui.heroWord
import io.github.xerootg.gemstone.ui.rememberHeroWord
import io.github.xerootg.gemstone.ui.RowText
import io.github.xerootg.gemstone.ui.GemText
import io.github.xerootg.gemstone.ui.GemType
import io.github.xerootg.gemstone.ui.hangFrom
import io.github.xerootg.gemstone.ui.gemUnits

/** Where the settings pages' content starts (units), and the room before their first row. */
const val SettingsTop = 75f
const val SettingsLead = 16f

/** The empty room after the last row, so it can scroll clear of the bottom (units). */
const val SettingsTail = 64f

/**
 * A row of the settings pages: one name, 48 units tall, 8 in, and nothing else on it. On a
 * page of choices [selected] says whether this is the current one: the current choice is at
 * full brightness and the others dimmed, and a screen reader hears which is selected. A row
 * that cannot be used ([blocked] says why) stays in place, greyed, with the reason under it.
 * [leading] stands before the name, as the accent page's swatches do; [nameModifier] lets a
 * [SettingLink] follow where its name is, for the header word to grow from. A name wraps to
 * [nameLines]; the top list keeps one.
 * [clickLabel] tells a screen reader what a tap does where the name alone does not. Where the
 * name alone does not say what the row is for (an "on" among several), [spoken] is what a
 * screen reader says for it instead. A row that is one of several that may be on at once is a
 * [checkbox] to a screen reader, rather than one choice of many. A row whose reason is already
 * said once above it, for all its neighbours, keeps it off the page ([showReason] false) and only
 * greys; a screen reader still hears it. [context] names what the row belongs to, for a screen
 * reader moving from control to control past rows whose names alone ("on", "off") say nothing.
 * [detail] is a line about the row under its name, in the dimmed paragraph type, as a reason is
 * shown, for a row that says how something is doing (a server and its state); [onLongClick] is
 * what holding the row does, where it does anything, and [holdLabel] names it for a screen reader.
 */
@Composable
fun SettingRow(
    name: String,
    modifier: Modifier = Modifier,
    selected: Boolean? = null,
    blocked: String? = null,
    nameModifier: Modifier = Modifier,
    nameLines: Int = 2,
    leading: (@Composable () -> Unit)? = null,
    clickLabel: String? = null,
    spoken: String? = null,
    checkbox: Boolean = false,
    showReason: Boolean = true,
    context: String? = null,
    detail: String? = null,
    onLongClick: (() -> Unit)? = null,
    holdLabel: String? = null,
    onClick: () -> Unit,
) {
    val palette = LocalPalette.current
    val hold = rememberHold()
    val color = when {
        blocked != null -> palette.faint
        selected == false -> palette.text.copy(alpha = 0.6f)
        else -> palette.text
    }
    Column(
        modifier
            .fillMaxWidth()
            .heightIn(min = gemUnits(48f))
            .then(if (blocked == null) Modifier.gemHold(hold, onLongClick, onClick, onClickLabel = clickLabel, onLongClickLabel = holdLabel) else Modifier)
            // One control to a screen reader: its name, the reason it is blocked, and its state,
            // even when a blocked row has no click to merge them.
            .semantics(mergeDescendants = true) {
                if (selected != null && checkbox) {
                    // Heard as checked or not, rather than selected.
                    toggleableState = ToggleableState(selected)
                    role = Role.Checkbox
                } else if (selected != null) {
                    this.selected = selected
                    role = Role.RadioButton
                } else {
                    role = Role.Button
                }
                if (blocked != null) disabled()
                if (spoken != null) contentDescription = spoken
                // Said after the state, so the state is still heard first.
                val unseen = blocked?.takeUnless { showReason }
                if (context != null || unseen != null) {
                    val state = when {
                        selected == null -> null
                        checkbox -> if (selected) "checked" else "not checked"
                        else -> if (selected) "selected" else "not selected"
                    }
                    stateDescription = listOfNotNull(state, context, unseen).joinToString(", ")
                }
            }
            .padding(horizontal = gemUnits(8f)),
    ) {
        // The name's line ends 40 down, so a reason under it and the row's foot keep their
        // places whatever the face puts below its baseline.
        Row(Modifier.heightIn(min = gemUnits(40f))) {
            if (leading != null) {
                // Centred on the name's 28-unit box, 12 below the row's top.
                Box(Modifier.padding(top = gemUnits(12f)).heightIn(min = gemUnits(28f)), contentAlignment = Alignment.Center) { leading() }
                Spacer(Modifier.width(gemUnits(8f)))
            }
            RowText(name, GemType.Setting, color, Modifier.hangFrom(12f, GemType.Setting).then(nameModifier), maxLines = nameLines, glow = { hold.level })
        }
        if (blocked != null && showReason) SettingHint(blocked, inset = false, top = 4f)
        if (detail != null) SettingHint(detail, inset = false, top = 4f)
        Spacer(Modifier.height(gemUnits(8f)))
    }
}

/**
 * A [SettingRow] that opens a page. Where the page's header word is the row's name, the name
 * grows into it when tapped and shrinks back into it on the way back: [open] is handed where the
 * name was, to push with the page, and the name hides while the header stands in for it. Where
 * the page is headed by another word ([title], when it is not [name]), a word taking the name's
 * place would be seen to swap, so [open] is handed nothing and the header grows from its default
 * place while the name stays put. [key] tells this name apart from others on the page that read
 * the same (two accounts with one label). The rest is as on [SettingRow].
 */
@Composable
fun SettingLink(
    name: String,
    modifier: Modifier = Modifier,
    title: String = name,
    key: String = name,
    blocked: String? = null,
    nameLines: Int = 2,
    clickLabel: String? = null,
    showReason: Boolean = true,
    detail: String? = null,
    onLongClick: (() -> Unit)? = null,
    holdLabel: String? = null,
    open: (HeroOrigin?) -> Unit,
) {
    val word = if (title == name) rememberHeroWord(key) else null
    SettingRow(
        name,
        modifier,
        blocked = blocked,
        nameModifier = word?.let { Modifier.heroWord(it, GemType.Setting) } ?: Modifier,
        nameLines = nameLines,
        clickLabel = clickLabel,
        showReason = showReason,
        detail = detail,
        onLongClick = onLongClick,
        holdLabel = holdLabel,
    ) { open(word?.origin()) }
}

/**
 * A line that says what a page does, or why a row cannot be used: the paragraph type, dimmed.
 * Lines under a page's header are [inset] 8 like its rows; under a row it already is. Its first
 * line's box starts [top] units below what comes before it, and it is placed by its baseline.
 */
@Composable
fun SettingHint(text: String, modifier: Modifier = Modifier, inset: Boolean = true, top: Float = 0f) {
    GemText(
        text,
        GemType.InfoBody,
        modifier.padding(start = gemUnits(if (inset) 8f else 0f), end = gemUnits(8f)).hangFrom(top, GemType.InfoBody),
        color = LocalPalette.current.text.copy(alpha = 0.6f),
        // Never cut short: the page scrolls, and a clipped reason says nothing.
        maxLines = Int.MAX_VALUE,
    )
}
