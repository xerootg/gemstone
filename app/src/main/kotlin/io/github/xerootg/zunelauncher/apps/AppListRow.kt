package io.github.xerootg.zunelauncher.apps

import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.data.AppEntry
import io.github.xerootg.zunelauncher.data.NotificationService
import io.github.xerootg.zunelauncher.data.Note
import io.github.xerootg.zunelauncher.data.Pin
import io.github.xerootg.zunelauncher.ui.LocalOverlay
import io.github.xerootg.zunelauncher.ui.LocalPalette
import io.github.xerootg.zunelauncher.ui.MenuAction
import io.github.xerootg.zunelauncher.ui.ZuneRow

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
 * [opensNotification] is false, where a tap always opens the app itself.
 */
@Composable
fun AppListRow(app: ZuneApp, entry: AppEntry, notes: List<Note>?, modifier: Modifier = Modifier, opensNotification: Boolean = true) {
    val overlay = LocalOverlay.current
    val palette = LocalPalette.current
    val current = notes.orEmpty()
    ZuneRow(
        title = entry.label,
        modifier = modifier,
        detail = if (current.isEmpty()) null else summarize(current),
        titleColor = if (current.isEmpty()) Color.Unspecified else palette.accent,
        leading = if (app.prefs.showIcons) ({ AppIcon(app.apps, entry) }) else null,
        onLongClick = {
            val pin = Pin.App(entry.key)
            val actions = ArrayList<MenuAction>()
            if (current.isNotEmpty()) {
                actions += MenuAction("open app") { launchApp(app, entry) }
                actions += MenuAction("clear notifications") { NotificationService.clear(current) }
            }
            actions += MenuAction(if (app.prefs.isPinned(pin)) "unpin from home" else "pin to home") { app.prefs.togglePin(pin) }
            actions += MenuAction("app info") { app.apps.openInfo(entry) }
            actions += MenuAction("uninstall") { app.apps.uninstall(entry) }
            overlay.show(entry.label, actions)
        },
        onClick = {
            val open = current.firstOrNull()?.open?.takeIf { opensNotification }
            if (open == null) {
                launchApp(app, entry)
            } else {
                try {
                    open.send()
                    app.prefs.noteLaunch(entry.key)
                } catch (e: Exception) {
                    Log.w("AppListRow", "notification intent failed, opening the app instead", e)
                    launchApp(app, entry)
                }
            }
        },
    )
}
