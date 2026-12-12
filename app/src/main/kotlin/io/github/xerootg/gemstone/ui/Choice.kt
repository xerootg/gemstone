package io.github.xerootg.gemstone.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selectableGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState

/*
 * How chosen state shows, everywhere: by brightness alone. What is chosen stands at full
 * brightness and what is not at [UnchosenAlpha]; there is no tick, box, toggle or colour. The
 * accent is kept for edge lines and the press highlight, never for the words of a list, so a
 * row's title takes only the tones of [TitleTone]. Besides edge lines, it marks only what is not a
 * list's words: a text box's cursor, a fill behind a tile's initial, a calendar's mark where it
 * has no colour of its own, the hold sheet's filling control, and the index letter under the
 * finger, which is the press highlight of the alphabet scrubber.
 *
 * Two shapes cover every picker:
 * - one value of several: a [ChoiceGroup], plain name rows one under another, the chosen one
 *   bright. An either-or value is two such rows, never one row that flips.
 * - several at once: each row is given `checked`, a parameter of both [GemRow] and [SettingRow],
 *   which dims its name while off and marks it [chosen] for a screen reader, and says "on" or
 *   "off" first in its line ([onOffLine]), so the state is in words as well as brightness.
 * Either way only the name dims: the line under it is already dimmer, and dimmed again it would
 * be hard to read. Neither shape flips one row's name in place, nor is heard as a switch.
 */

/** How bright an unchosen option is, against a chosen one at full. */
const val UnchosenAlpha = 0.6f

/** The brightness of an option: full when [isChosen], dimmed when not. */
fun chosenAlpha(isChosen: Boolean): Float = if (isChosen) 1f else UnchosenAlpha

/**
 * What a screen reader hears for a row of a picker where several may be on at once: a check box,
 * checked or not. The rows apply it outside their own semantics, so it stands over their plain
 * button role; pages give the rows `checked` rather than using it themselves.
 */
fun Modifier.chosen(isChosen: Boolean): Modifier =
    semantics {
        toggleableState = ToggleableState(isChosen)
        role = Role.Checkbox
    }

/** The line under a row of a several-at-once picker: "on" or "off" first, then [more], between dots. */
fun onOffLine(isChosen: Boolean, vararg more: String?): String =
    (listOf(if (isChosen) "on" else "off") + more.mapNotNull { it?.takeIf(String::isNotBlank) }).joinToString(" · ")

/**
 * The tones a list row's title takes: [Full] for the text colour, [Dim] for something finished,
 * such as a ticked task, and [Greyed] for one that cannot be used as it is. There is no accent
 * among them.
 */
enum class TitleTone { Full, Dim, Greyed }

/**
 * One option of a [ChoiceGroup]: its [value], the [name] its row shows, and, as on any settings
 * row, why it cannot be chosen ([blocked], with [showReason] false where the reason is said once
 * above the group), a line about it ([detail]), what a screen reader says for it where the name
 * alone does not ([spoken]) and a picture before the name ([leading]).
 */
class ChoiceOption<out T>(
    val value: T,
    val name: String,
    val blocked: CharSequence? = null,
    val detail: CharSequence? = null,
    val spoken: String? = null,
    val showReason: Boolean = true,
    val leading: (@Composable () -> Unit)? = null,
)

/**
 * One value picked from several: each option a plain name row, one under another, the [chosen]
 * one at full brightness and the rest dimmed, heard by a screen reader as one group of which one
 * is selected. [chosen] may be null while the current value is not known, and then every row is
 * at full brightness with none marked. A tap on any usable row calls [onChoose] with its value,
 * the chosen one too. [context] names what the options belong to for a screen reader, and a name
 * wraps to [nameLines].
 */
@Composable
fun <T : Any> ChoiceGroup(
    options: List<ChoiceOption<T>>,
    chosen: T?,
    modifier: Modifier = Modifier,
    context: String? = null,
    nameLines: Int = 2,
    onChoose: (T) -> Unit,
) {
    Column(modifier.semantics { selectableGroup() }) {
        for (option in options) {
            SettingRow(
                option.name,
                // Heard as one of a set of radio buttons even while none is marked, so the rows
                // do not change kind when the value arrives; this stands over the row's own role.
                Modifier.semantics { role = Role.RadioButton },
                selected = if (chosen == null) null else option.value == chosen,
                blocked = option.blocked,
                nameLines = nameLines,
                leading = option.leading,
                spoken = option.spoken,
                showReason = option.showReason,
                context = context,
                detail = option.detail,
            ) { onChoose(option.value) }
        }
    }
}
