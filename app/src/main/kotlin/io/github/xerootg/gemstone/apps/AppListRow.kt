package io.github.xerootg.gemstone.apps

import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import io.github.xerootg.gemstone.LocalOpen
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.data.AppEntry
import io.github.xerootg.gemstone.data.NotificationService
import io.github.xerootg.gemstone.data.Note
import io.github.xerootg.gemstone.ui.LocalOverlay
import io.github.xerootg.gemstone.ui.LocalPalette
import io.github.xerootg.gemstone.ui.RowPicture
import io.github.xerootg.gemstone.ui.RowPictureLarge
import io.github.xerootg.gemstone.ui.GemRow
import io.github.xerootg.gemstone.ui.gemUnits
import kotlinx.coroutines.launch

fun launchApp(app: GemApp, entry: AppEntry) {
    if (app.apps.launch(entry)) app.prefs.noteLaunch(entry.key)
}

/** One line for an app's notifications: the newest one, and how many more are behind it. */
fun summarize(notes: List<Note>): String {
    val newest = notes.first()
    val line = listOf(newest.title, newest.text).filter { it.isNotBlank() }.joinToString(": ")
    return if (notes.size > 1) "$line  +${notes.size - 1}" else line
}

/**
 * An app as a list row. Its notifications fold into the row: the name takes the accent colour
 * and the newest notification shows underneath. Tapping then opens that notification, unless
 * [opensNotification] is false, where a tap always opens the app itself. A [hidden] app, found
 * by its whole name, is greyed with a line saying so, and still opens. With [largeIcon] the
 * icon takes the room of a person's picture, as on the messaging page. [noteLine] is the line its
 * notifications make under the name: by default the newest one and how many more are behind it.
 */
@Composable
fun AppListRow(
    app: GemApp,
    entry: AppEntry,
    notes: List<Note>?,
    modifier: Modifier = Modifier,
    opensNotification: Boolean = true,
    hidden: Boolean = false,
    largeIcon: Boolean = false,
    noteLine: (List<Note>) -> String = ::summarize,
) {
    val overlay = LocalOverlay.current
    val open = LocalOpen.current
    val scope = rememberCoroutineScope()
    val palette = LocalPalette.current
    val current = notes.orEmpty()
    GemRow(
        title = entry.label,
        modifier = modifier,
        detail = when {
            hidden -> "hidden; hold to show it again"
            current.isEmpty() -> null
            else -> noteLine(current)
        },
        titleColor = when {
            hidden -> palette.faint
            current.isEmpty() -> Color.Unspecified
            else -> palette.accent
        },
        leading = if (app.prefs.showIcons) ({ AppIcon(app.apps, entry, gemUnits(if (largeIcon) RowPictureLarge else RowPicture)) }) else null,
        pictureRow = largeIcon,
        onLongClick = { scope.launch { showAppMenu(app, overlay, open, entry, current) } },
        onClick = {
            // Through the service, which lets the app's screen open from the background; the app
            // itself opens when the notification leads nowhere or has gone.
            val key = current.firstOrNull()?.key?.takeIf { opensNotification }
            if (key != null && NotificationService.open(key)) app.prefs.noteLaunch(entry.key) else launchApp(app, entry)
        },
    )
}
