package io.github.xerootg.zunelauncher.apps

import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import io.github.xerootg.zunelauncher.LocalOpen
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.data.AppEntry
import io.github.xerootg.zunelauncher.data.NotificationService
import io.github.xerootg.zunelauncher.data.Note
import io.github.xerootg.zunelauncher.ui.LocalOverlay
import io.github.xerootg.zunelauncher.ui.LocalPalette
import io.github.xerootg.zunelauncher.ui.RowPicture
import io.github.xerootg.zunelauncher.ui.RowPictureLarge
import io.github.xerootg.zunelauncher.ui.ZuneRow
import io.github.xerootg.zunelauncher.ui.zuneUnits
import kotlinx.coroutines.launch

fun launchApp(app: ZuneApp, entry: AppEntry) {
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
 * icon takes the room of a person's picture, as on the messaging page.
 */
@Composable
fun AppListRow(
    app: ZuneApp,
    entry: AppEntry,
    notes: List<Note>?,
    modifier: Modifier = Modifier,
    opensNotification: Boolean = true,
    hidden: Boolean = false,
    largeIcon: Boolean = false,
) {
    val overlay = LocalOverlay.current
    val open = LocalOpen.current
    val scope = rememberCoroutineScope()
    val palette = LocalPalette.current
    val current = notes.orEmpty()
    ZuneRow(
        title = entry.label,
        modifier = modifier,
        detail = when {
            hidden -> "hidden; hold to show it again"
            current.isEmpty() -> null
            else -> summarize(current)
        },
        titleColor = when {
            hidden -> palette.faint
            current.isEmpty() -> Color.Unspecified
            else -> palette.accent
        },
        leading = if (app.prefs.showIcons) ({ AppIcon(app.apps, entry, zuneUnits(if (largeIcon) RowPictureLarge else RowPicture)) }) else null,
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
