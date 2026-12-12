package io.github.xerootg.gemstone.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import io.github.xerootg.gemstone.automation.moveEntries
import io.github.xerootg.gemstone.data.Prefs
import io.github.xerootg.gemstone.ui.LocalOverlay
import io.github.xerootg.gemstone.ui.Explain
import io.github.xerootg.gemstone.ui.GroupGap
import io.github.xerootg.gemstone.ui.Heading
import io.github.xerootg.gemstone.ui.SettingRow

/**
 * The parts of home's quick list in their order, each folded or open, and how the "new" part
 * shows notifications. Every change shows on home at once. A tap folds or opens a part, as its
 * heading on home does; holding a part offers move up and move down, which a screen reader also
 * offers as actions on the row itself.
 */
@Composable
internal fun HomeSectionsSettings(prefs: Prefs) {
    val overlay = LocalOverlay.current
    Explain(
        "the parts of home's quick list, top to bottom. earbuds, now playing, new, history and today show only when they hold something; today needs calendar access. " +
            "tap a part to fold it to its heading or open it again, as its heading on home does; hold it to move it.",
    )
    val order = prefs.homeOrder
    for ((index, section) in order.withIndex()) key(section) {
        val folded = section in prefs.homeFolded
        val moves = moveEntries(index, order.size) { prefs.moveHomeSection(section, it) }
        SettingRow(
            section.label,
            modifier = Modifier.semantics {
                customActions = moves.filter { it.blocked == null }.map { move -> CustomAccessibilityAction(move.label) { move.run(); true } }
            },
            detail = if (folded) "folded: home shows only its heading" else "open",
            clickLabel = if (folded) "open" else "fold",
            onLongClick = { overlay.show(section.label, moves) },
            holdLabel = "move",
        ) { prefs.toggleHomeFolded(section) }
    }
    Heading("notifications under new", gap = GroupGap)
    Explain("each app with its newest notification, or each app once with how many it has, opening out to all of them.", top = 4f)
    Choices(NotesViewChoices, prefs.notesView, prefs::chooseNotesView, spoken = "notifications on home")
}
