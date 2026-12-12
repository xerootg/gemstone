package io.github.xerootg.gemstone.automation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import io.github.xerootg.gemstone.Screen
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.data.Pin
import io.github.xerootg.gemstone.ui.ChoiceGroup
import io.github.xerootg.gemstone.ui.ChoiceOption
import io.github.xerootg.gemstone.ui.LocalOverlay
import io.github.xerootg.gemstone.ui.MenuAction
import io.github.xerootg.gemstone.ui.GemRow
import io.github.xerootg.gemstone.ui.waiting
import io.github.xerootg.gemstone.ui.TitleTone

/** The pin for [action]; its name on one line, as the pins are kept a line each. */
fun actionPin(action: AutomationAction) = Pin.Action(action.id, action.name.replace('\n', ' '))

/** The hold-menu entry that pins [action] to home, or takes its pin off. */
fun pinEntry(app: GemApp, action: AutomationAction): MenuAction {
    val pin = actionPin(action)
    return MenuAction(if (app.prefs.isPinned(pin)) "unpin from home" else "pin to home") { app.prefs.togglePin(pin) }
}

/**
 * The hold-menu entry that opens where an action is set up, [place] in settings: the page it
 * was chosen or written on. Everything about choosing and changing actions is there.
 */
fun settingsEntry(open: (Screen) -> Unit, place: Screen) = MenuAction("open in settings") { open(place) }

/** Move up and move down for the row at [index] of [count], greyed at either end. */
fun moveEntries(index: Int, count: Int, move: (Int) -> Unit) = listOf(
    MenuAction("move up", blocked = if (index == 0) "already first" else null) { move(-1) },
    MenuAction("move down", blocked = if (index == count - 1) "already last" else null) { move(1) },
)

/**
 * The line under an action's row: what its latest firing said while that is shown, else
 * [line]. An action with a live state shows that state once a firing has gone through, since
 * the state says more than "done"; a failure or a firing under way is always said, a firing
 * under way as a waiting line.
 */
fun actionLine(action: AutomationAction, feedback: Feedback?, line: String?): CharSequence? = when {
    feedback == null -> line
    feedback.sending -> waiting(feedback.line)
    feedback.failed || action.state == null -> feedback.line
    else -> line
}

/**
 * A row for one action. A tap does what [tap] decides: fires a plain action through the app's
 * firer, opens the confirmation for a guarded one through [onConfirm], or nothing for one that
 * is blocked, whose row is greyed with the reason under it. Holding opens [menu].
 */
@Composable
fun ActionRow(
    app: GemApp,
    action: AutomationAction,
    line: String?,
    menu: List<MenuAction>,
    onConfirm: (Confirmation) -> Unit,
) {
    val overlay = LocalOverlay.current
    val feedback = app.automation.firer.feedback.collectAsState().value[action.id]
    val detail = actionLine(action, feedback, action.blocked ?: line)
    GemRow(
        action.name,
        detail = detail,
        tone = if (action.blocked != null) TitleTone.Greyed else TitleTone.Full,
        onLongClick = { overlay.show(action.name, menu) },
        // A screen reader would read the dot between a state and its age aloud: a pause instead.
        description = detail?.toString()?.takeIf { " · " in it }?.let { "${action.name}, ${it.replace(" · ", ", ")}" },
    ) {
        when (val decided = tap(action)) {
            is Tap.Fire -> app.automation.firer.fire(decided.request)
            is Confirmation -> onConfirm(decided)
            is Tap.Wait -> Unit
        }
    }
}

/**
 * A form's plain-or-guarded choice: two rows, the chosen one bright. A tap on either gives
 * [onChoose] whether the action is to be guarded.
 */
@Composable
fun GuardedChoice(guarded: Boolean, onChoose: (Boolean) -> Unit) {
    ChoiceGroup(
        listOf(
            ChoiceOption(false, "plain", detail = "fires on one tap"),
            ChoiceOption(true, "guarded", detail = "fires only after a confirmation and a hold"),
        ),
        guarded,
        context = "firing",
        onChoose = onChoose,
    )
}
