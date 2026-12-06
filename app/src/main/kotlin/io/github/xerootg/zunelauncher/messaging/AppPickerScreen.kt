package io.github.xerootg.zunelauncher.messaging

import io.github.xerootg.zunelauncher.ui.hangFrom
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.apps.AppIcon
import io.github.xerootg.zunelauncher.data.AppEntry
import io.github.xerootg.zunelauncher.ui.LetteredList
import io.github.xerootg.zunelauncher.ui.LocalPalette
import io.github.xerootg.zunelauncher.ui.RowPictureLarge
import io.github.xerootg.zunelauncher.ui.ZuneRow
import io.github.xerootg.zunelauncher.ui.ZuneScreen
import io.github.xerootg.zunelauncher.ui.ZuneText
import io.github.xerootg.zunelauncher.ui.ZuneType
import io.github.xerootg.zunelauncher.ui.lettered
import io.github.xerootg.zunelauncher.ui.zuneUnits

/**
 * Every installed app, each switched on or off for the messaging page. Until the owner first
 * changes one, the suggested apps are the ones switched on; any change saves the whole choice.
 */
@Composable
fun AppPickerScreen(app: ZuneApp) {
    val inbox = rememberInbox(app)
    val palette = LocalPalette.current
    ZuneScreen("choose apps") {
        ZuneText(
            if (inbox.saved) {
                "apps switched on show their new conversations under messaging"
            } else {
                "apps switched on show their new conversations under messaging. these are suggestions and are not saved until you change one"
            },
            ZuneType.Detail,
            Modifier.padding(horizontal = zuneUnits(8f)).hangFrom(8f, ZuneType.Detail).padding(bottom = zuneUnits(8f)),
            color = palette.dim,
            maxLines = 4,
        )
        val list = remember(inbox.apps) { lettered(inbox.apps, AppEntry::label) { it.owner } }
        LetteredList(list, Modifier.weight(1f)) { entry, slot ->
            val on = entry.owner in inbox.chosen
            ZuneRow(
                title = entry.label,
                modifier = slot,
                detail = pickerLine(on, entry.owner in inbox.suggested),
                titleColor = if (on) palette.accent else Color.Unspecified,
                leading = if (app.prefs.showIcons) ({ AppIcon(app.apps, entry, zuneUnits(RowPictureLarge)) }) else null,
                pictureRow = true,
                onClick = {
                    app.prefs.chooseMessagingApps(toggledApps(app.prefs.messagingApps, inbox.suggested, entry.owner, !on))
                },
            )
        }
    }
}
