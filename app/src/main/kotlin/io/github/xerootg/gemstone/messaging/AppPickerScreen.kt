package io.github.xerootg.gemstone.messaging

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.apps.AppIcon
import io.github.xerootg.gemstone.data.AppEntry
import io.github.xerootg.gemstone.ui.LetteredList
import io.github.xerootg.gemstone.ui.RowPictureLarge
import io.github.xerootg.gemstone.ui.GemRow
import io.github.xerootg.gemstone.ui.GemScreen
import io.github.xerootg.gemstone.ui.lettered
import io.github.xerootg.gemstone.ui.gemUnits
import io.github.xerootg.gemstone.ui.Explain
import io.github.xerootg.gemstone.ui.chosen
import io.github.xerootg.gemstone.ui.onOffLine

/**
 * Every installed app, each switched on or off for the messaging page. Until the owner first
 * changes one, the suggested apps are the ones switched on; any change saves the whole choice.
 */
@Composable
fun AppPickerScreen(app: GemApp) {
    val inbox = rememberInbox(app)
    GemScreen("choose apps") {
        Explain(
            if (inbox.saved) {
                "apps switched on show their new conversations under messaging"
            } else {
                "apps switched on show their new conversations under messaging. these are suggestions and are not saved until you change one"
            },
            form = true,
        )
        val list = remember(inbox.apps) { lettered(inbox.apps, AppEntry::label) { it.owner } }
        LetteredList(list, Modifier.weight(1f)) { entry ->
            val on = entry.owner in inbox.chosen
            GemRow(
                title = entry.label,
                modifier = Modifier.chosen(on),
                detail = onOffLine(on, "suggested".takeIf { entry.owner in inbox.suggested }),
                leading = if (app.prefs.showIcons) ({ AppIcon(app.apps, entry, gemUnits(RowPictureLarge)) }) else null,
                pictureRow = true,
                onClick = {
                    app.prefs.chooseMessagingApps(toggledApps(app.prefs.messagingApps, inbox.suggested, entry.owner, !on))
                },
            )
        }
    }
}
