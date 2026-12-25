package io.github.xerootg.gemstone.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.apps.AppListRow
import io.github.xerootg.gemstone.apps.launchApp
import io.github.xerootg.gemstone.data.AppEntry
import io.github.xerootg.gemstone.data.NotificationService
import io.github.xerootg.gemstone.motion.GemMotion
import io.github.xerootg.gemstone.motion.Settle
import io.github.xerootg.gemstone.motion.gemHold
import io.github.xerootg.gemstone.motion.rememberHold
import io.github.xerootg.gemstone.ui.Dimmed
import io.github.xerootg.gemstone.ui.Quieter
import io.github.xerootg.gemstone.ui.GemIcon
import io.github.xerootg.gemstone.ui.GemRow
import io.github.xerootg.gemstone.ui.GemType
import io.github.xerootg.gemstone.ui.GlyphMark
import io.github.xerootg.gemstone.ui.LocalPalette
import io.github.xerootg.gemstone.ui.RowPicture
import io.github.xerootg.gemstone.ui.RowText
import io.github.xerootg.gemstone.ui.TypeRule
import io.github.xerootg.gemstone.ui.baselineAt
import io.github.xerootg.gemstone.ui.baselineBelow
import io.github.xerootg.gemstone.ui.gemUnits
import io.github.xerootg.gemstone.ui.hangFrom

// A quick-list heading's band and where its text hangs in it, in units, and how far in it starts
// from a row's own edge.
private const val HeadingBand = 92f
private const val HeadingTop = 30f
private const val HeadingLeft = 4f

// How far short of the list's right edge a heading's chevron must end, in units: as far as rows
// keep from it, so the whole chevron ends where the rows' words do. The menu at the back beside
// the list takes a tap only where it draws, its words and play button, so it never covers them.
private const val HeadingRight = 8f

// The fold mark's box, in units. A glyph draws a third of its box across (the rest is room for a
// ring it does not have here), so the chevron shows about 14 units wide.
private const val MarkBox = 40f

// The room between the heading's word, its count and the fold mark's chevron, in units.
private const val HeadingGap = 5f

// The share of a glyph's box its chevron covers across: twice its 0.17 radius.
private const val MarkShare = 0.34f

/** How many a folded part holds, after its heading word: the size of a row's name, so it reads as a figure beside the word. */
private val CountType = GemType.Item

/**
 * One part of the quick list: its [heading], which folds or opens it with a tap, then its rows.
 * Folded, only the heading shows, with [count] after the word when the part holds anything
 * countable. The rows fold away under the heading and open out again from it.
 */
@Composable
internal fun QuickSection(
    heading: String,
    folded: Boolean,
    count: Int?,
    onToggle: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    QuickHeading(heading, count?.takeIf { folded && it > 0 }, folded, onToggle)
    Folding(!folded, content)
}

/**
 * A heading over a part of the quick list: a large dim word in a tall band, the whole band a
 * button that folds the part or opens it. A chevron after the word points down while the part is
 * open and turns to point along the word while it is folded. Other lists that fold in parts use
 * it too, with [onHold] for the part's own menu.
 */
@Composable
internal fun QuickHeading(text: String, count: Int?, folded: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier, onHold: (() -> Unit)? = null) {
    val hold = rememberHold()
    val dim = LocalPalette.current.text.copy(alpha = Quieter)
    val turn by animateFloatAsState(if (folded) -90f else 0f, tween(GemMotion.Fold, easing = Settle.Standard), label = "fold")
    // The count shares the word's baseline; the chevron stands in the middle of its small letters.
    val baseline = baselineBelow(HeadingTop, GemType.QuickHeading)
    val markMiddle = baseline - TypeRule.emUnits(GemType.QuickHeading.fontSize.value) * XHeight / 2f
    val unit = gemUnits(1f)
    Layout(
        modifier = modifier
            .fillMaxWidth()
            .height(gemUnits(HeadingBand))
            .gemHold(hold, onHold, onToggle, onClickLabel = if (folded) "open" else "fold", onLongClickLabel = onHold?.let { "menu" })
            .semantics(mergeDescendants = true) {
                heading()
                stateDescription = if (folded) "collapsed" else "expanded"
                if (folded) expand { onToggle(); true } else collapse { onToggle(); true }
            },
        content = {
            RowText(text, GemType.QuickHeading, dim, Modifier.hangFrom(HeadingTop, GemType.QuickHeading), glow = hold::level)
            GlyphMark(GemIcon.More, gemUnits(MarkBox), dim, Modifier.graphicsLayer { rotationZ = turn })
            if (count != null) RowText(count.toString(), CountType, dim, Modifier.baselineAt(baseline), glow = hold::level)
        },
    ) { measurables, constraints ->
        // The word is measured with no width limit, so it never breaks or clips; the count and the
        // chevron follow it. The chevron ends short of the list's right edge, where the rows' words
        // do, never out past the list toward the menu beside it. A word too long for that shrinks
        // to fit, on its baseline, rather than pushing the chevron past.
        val room = constraints.maxHeight
        val word = measurables[0].measure(Constraints(maxHeight = room))
        val mark = measurables[1].measure(Constraints())
        val figure = measurables.getOrNull(2)?.measure(Constraints(maxHeight = room))
        val gap = (unit * HeadingGap).roundToPx()
        val left = (unit * HeadingLeft).roundToPx()
        val chevron = (mark.width * MarkShare).toInt()
        val trail = gap + (figure?.let { it.width + gap } ?: 0) + chevron
        val wordRoom = constraints.maxWidth - (unit * HeadingRight).roundToPx() - left - trail
        val shrink = if (word.width > wordRoom && word.width > 0) (wordRoom.toFloat() / word.width).coerceAtLeast(0f) else 1f
        val baselinePx = (unit * baseline).toPx()
        layout(constraints.maxWidth, room) {
            var x = left
            if (shrink < 1f) {
                val pivot = TransformOrigin(0f, if (word.height > 0) baselinePx / word.height else 0f)
                word.placeWithLayer(x, 0) {
                    scaleX = shrink
                    scaleY = shrink
                    transformOrigin = pivot
                }
            } else {
                word.place(x, 0)
            }
            x += (word.width * shrink).toInt() + gap
            if (figure != null) {
                figure.place(x, 0)
                x += figure.width + gap
            }
            // Placed by the chevron itself, not its box, which is mostly blank.
            val blank = (mark.width * (1f - MarkShare) / 2f).toInt()
            mark.place(x - blank, (unit * markMiddle).roundToPx() - mark.height / 2)
        }
    }
}

/** The height of the type's small letters, as a share of its size. */
private const val XHeight = 0.5f

/**
 * Rows that fold away upward under whatever stands above them, and open out downward from it.
 * The fold clips them only while it moves; at rest a row may draw past its bounds, as a held
 * cover's frame does on the quick list.
 */
@Composable
internal fun Folding(open: Boolean, content: @Composable ColumnScope.() -> Unit) {
    val size = tween<IntSize>(GemMotion.Fold, easing = Settle.Standard)
    val fade = tween<Float>(GemMotion.Fold, easing = Settle.Standard)
    AnimatedVisibility(
        open,
        enter = expandVertically(size, expandFrom = Alignment.Top) + fadeIn(fade),
        exit = shrinkVertically(size, shrinkTowards = Alignment.Top) + fadeOut(fade),
    ) {
        Column(content = content)
    }
}

// The width of an app's expander at the right of its row, in units, and how far it stops short of
// the list's right edge. The menu's close strip beside the list is drawn over it, at the menu's
// back depth, so tilt slides the strip toward the list by up to its drawn shift at that depth and
// the tilt cap (about six and a half units). The expander's edge must sit further from the strip
// than that with the device flat; sixteen units leaves it nearly eight clear.
private const val ExpanderWidth = 48f
private const val ExpanderRight = 16f

// How far an app's notifications stand in under it, in units: past its icon, or a step in without icons.
private const val NoteIndentIcon = RowPicture + 9f
private const val NoteIndentPlain = 16f

/**
 * The "new" part grouped by app: one row an app, with how many notifications it has, and an
 * expander beside it that opens all of them under it, newest first. The app's row opens the app;
 * a notification's row opens that notification, as tapping it in the shade would, or the app
 * when it leads nowhere or has gone. [open] holds the apps opened out.
 */
@Composable
internal fun GroupedNotes(app: GemApp, groups: List<Pair<AppEntry, NoteGroup>>, open: Set<String>, onToggle: (String) -> Unit) {
    val indent = gemUnits(if (app.prefs.showIcons) NoteIndentIcon else NoteIndentPlain)
    for ((entry, group) in groups) key(group.owner) {
        val opened = group.owner in open
        Row(Modifier.fillMaxWidth().padding(end = gemUnits(ExpanderRight))) {
            AppListRow(app, entry, group.notes, Modifier.weight(1f), opensNotification = false, noteLine = { notificationCount(it.size) })
            Expander(opened, entry.label) { onToggle(group.owner) }
        }
        Folding(opened) {
            for (note in group.notes) key(note.key) {
                GemRow(
                    title = note.title.ifBlank { entry.label },
                    modifier = Modifier.padding(start = indent),
                    detail = note.text.takeIf { it.isNotBlank() },
                ) {
                    if (NotificationService.open(note.key)) app.prefs.noteLaunch(entry.key) else launchApp(app, entry)
                }
            }
        }
    }
}

/** The chevron beside a grouped app's row, a cell as tall as the row: down while its notifications show, along the row while they are folded. */
@Composable
private fun Expander(open: Boolean, name: String, onToggle: () -> Unit) {
    val palette = LocalPalette.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val turn by animateFloatAsState(if (open) 0f else -90f, tween(GemMotion.Fold, easing = Settle.Standard), label = "expander")
    Box(
        Modifier
            .size(gemUnits(ExpanderWidth), gemUnits(64f))
            .clickable(source, indication = null, onClickLabel = if (open) "hide them" else "show them", onClick = onToggle)
            .semantics {
                role = Role.Button
                contentDescription = "$name notifications"
                stateDescription = if (open) "expanded" else "collapsed"
            },
        contentAlignment = Alignment.Center,
    ) {
        GlyphMark(
            GemIcon.More,
            gemUnits(MarkBox),
            palette.text.copy(alpha = if (pressed) 1f else Dimmed),
            Modifier.graphicsLayer { rotationZ = turn },
        )
    }
}
