package io.github.xerootg.gemstone.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

/*
 * A page's own actions (play, open in its app, add a place) stand as round buttons on one row at
 * the top of its scrolling area, ahead of its content, never as rows mixed in with it or trailing
 * after it. Item pages, pages about one person or conversation, and plain pages with commands all
 * use this one row.
 */

/**
 * One toolbar button. [description] is read out by screen readers. One that cannot be used now
 * is greyed and, where [why] is given, the toolbar says why under its row.
 */
class ToolbarAction(val icon: GemIcon, val description: String, val enabled: Boolean = true, val why: String? = null, val run: () -> Unit)

/** The units between the toolbar's left edge and the screen's: its first cell starts off the edge, so its icon stands 36 in. */
private const val ToolbarLeft = -14f

/**
 * The row of round buttons at the top of a list, the reasons any greyed one cannot be used, and
 * then the gap of [gap] units that follows it.
 */
@Composable
fun GemToolbar(actions: List<ToolbarAction>, modifier: Modifier = Modifier, gap: Float = ToolbarGapRoom) {
    Column(modifier) {
        // Three 100-unit cells are wider than the canvas: measure unbounded so the last is not
        // squeezed into what is left.
        Row(Modifier.wrapContentWidth(Alignment.Start, unbounded = true).offset(x = gemUnits(ToolbarLeft))) {
            for (action in actions) {
                RoundButton(action.icon, RoundSpec.Toolbar, enabled = action.enabled, description = action.description, onClick = action.run)
            }
        }
        for (why in toolbarReasons(actions)) Explain(why, form = true)
        Spacer(Modifier.height(gemUnits(gap)))
    }
}

/** What the toolbar says under its row: the reason of each greyed button that gives one, in order, each once. */
internal fun toolbarReasons(actions: List<ToolbarAction>): List<String> =
    actions.filter { !it.enabled }.mapNotNull { it.why }.distinct()
