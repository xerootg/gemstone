package io.github.xerootg.gemstone.messaging

import io.github.xerootg.gemstone.ui.hangFrom
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.apps.AppIcon
import io.github.xerootg.gemstone.data.AppEntry
import io.github.xerootg.gemstone.ui.LetteredList
import io.github.xerootg.gemstone.ui.LocalPalette
import io.github.xerootg.gemstone.ui.RowPictureLarge
import io.github.xerootg.gemstone.ui.GemRow
import io.github.xerootg.gemstone.ui.GemScreen
import io.github.xerootg.gemstone.ui.GemText
import io.github.xerootg.gemstone.ui.GemType
import io.github.xerootg.gemstone.ui.lettered
import io.github.xerootg.gemstone.ui.gemUnits

/**
 * Every installed app, each switched on or off for the messaging page. Until the owner first
 * changes one, the suggested apps are the ones switched on; any change saves the whole choice.
 */
@Composable
fun AppPickerScreen(app: GemApp) {
    val inbox = rememberInbox(app)
    val palette = LocalPalette.current
    GemScreen("choose apps") {
        GemText(
            if (inbox.saved) {
                "apps switched on show their new conversations under messaging"
            } else {
                "apps switched on show their new conversations under messaging. these are suggestions and are not saved until you change one"
            },
            GemType.Detail,
            Modifier.padding(horizontal = gemUnits(8f)).hangFrom(8f, GemType.Detail).padding(bottom = gemUnits(8f)),
            color = palette.dim,
            maxLines = 4,
        )
        val list = remember(inbox.apps) { lettered(inbox.apps, AppEntry::label) { it.owner } }
        LetteredList(list, Modifier.weight(1f)) { entry, slot ->
            val on = entry.owner in inbox.chosen
            GemRow(
                title = entry.label,
                modifier = slot,
                detail = pickerLine(on, entry.owner in inbox.suggested),
                titleColor = if (on) palette.accent else Color.Unspecified,
                leading = if (app.prefs.showIcons) ({ AppIcon(app.apps, entry, gemUnits(RowPictureLarge)) }) else null,
                pictureRow = true,
                onClick = {
                    app.prefs.chooseMessagingApps(toggledApps(app.prefs.messagingApps, inbox.suggested, entry.owner, !on))
                },
            )
        }
    }
}
