package io.github.xerootg.zunelauncher.apps

import io.github.xerootg.zunelauncher.Screen
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.data.AppEntry
import io.github.xerootg.zunelauncher.data.NotificationService
import io.github.xerootg.zunelauncher.data.Note
import io.github.xerootg.zunelauncher.data.Pin
import io.github.xerootg.zunelauncher.ui.MenuAction
import io.github.xerootg.zunelauncher.ui.OverlayState
import io.github.xerootg.zunelauncher.updates.Obtainium
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

// The newest hold on an app; only its menu may open. Read and written on the main thread.
private var latestMenu = 0

// Where shortcut lookups run; one given up on finishes here and its answer is dropped.
private val ShortcutLookups = CoroutineScope(SupervisorJob() + Dispatchers.IO)

/** How long a hold waits for an app's shortcuts before its menu opens without them: six frames. */
private const val ShortcutWaitMs = 100L

/**
 * The menu held open on an app: the app's own shortcuts first, where the system shows them to
 * this launcher, then what the launcher does with the app. Holding a shortcut offers to pin it.
 * The shortcuts and the settings apps are asked of the system off the main thread. A slow answer
 * about shortcuts is not waited for, so the menu opens while the finger is still on the row; it
 * opens without them that once. An app a catalogue says is built from a GitHub repository can be
 * added to Obtainium, greyed with the reason while Obtainium is not installed.
 */
suspend fun showAppMenu(app: ZuneApp, overlay: OverlayState, open: (Screen) -> Unit, entry: AppEntry, notes: List<Note>) {
    val request = ++latestMenu
    // Outside this coroutine, so giving up on it does not wait for the system's answer.
    val asked = ShortcutLookups.async { app.shortcuts.of(entry) }
    val settings = withContext(Dispatchers.IO) { app.apps.settingsPackages() }
    val obtainium = withContext(Dispatchers.IO) { Obtainium.installed(app) }
    val shortcuts = withTimeoutOrNull(ShortcutWaitMs) { asked.await() }.orEmpty()
    // A later hold, or another menu opened meanwhile, wins over this one.
    if (request != latestMenu || overlay.actions != null) return
    val actions = ArrayList<MenuAction>()
    for (shortcut in shortcuts) {
        val label = shortcut.shortLabel?.toString()?.takeIf { it.isNotBlank() } ?: continue
        val pin = Pin.Shortcut(entry.key, shortcut.id, label)
        actions += MenuAction(
            label,
            hold = { overlay.show(label, listOf(pinAction(app, pin))) },
            holdLabel = pinLabel(app, pin),
        ) { startShortcut(app, overlay, pin) }
    }
    if (notes.isNotEmpty()) {
        actions += MenuAction("open app") { launchApp(app, entry) }
        actions += MenuAction("clear notifications") { NotificationService.clear(notes) }
    }
    actions += pinAction(app, Pin.App(entry.key))
    actions += MenuAction("rename") { open(Screen.RenameApp(entry.key)) }
    actions += if (entry.key in app.prefs.hiddenApps.value) {
        MenuAction("show in lists again") { app.prefs.hideApp(entry.key, false) }
    } else {
        // The code's package is the everyday copy's id, which the second copy's id extends.
        val launcher = ZuneApp::class.java.name.substringBeforeLast('.')
        val blocked = hideBlocked(entry.component.packageName, launcher, settings)
        MenuAction("hide", blocked = blocked) { app.prefs.hideApp(entry.key, true) }
    }
    // Where a catalogue knows the app is built from a GitHub repository, Obtainium can follow it.
    app.market.value.firstNotNullOfOrNull { it.apps?.repository(entry.component.packageName) }?.let { repository ->
        val blocked = Obtainium.NotInstalled.takeUnless { obtainium }
        actions += MenuAction("add to obtainium", blocked = blocked) { Obtainium.add(app, repository) }
    }
    actions += MenuAction("app info") { app.apps.openInfo(entry) }
    actions += MenuAction("uninstall") { app.apps.uninstall(entry) }
    overlay.show(entry.label, actions)
}

private fun pinLabel(app: ZuneApp, pin: Pin) = if (app.prefs.isPinned(pin)) "unpin from home" else "pin to home"

/** Pins [pin] to home, or unpins it when it already is. */
fun pinAction(app: ZuneApp, pin: Pin) = MenuAction(pinLabel(app, pin)) {
    app.prefs.togglePin(pin)
    if (pin is Pin.Shortcut) app.keepShortcutsPinned(pin.appKey)
}

/**
 * Starts the shortcut [pin]. One the app will not start opens a menu saying so, in place of a
 * tap that seems to do nothing, with the choice to unpin it.
 */
fun startShortcut(app: ZuneApp, overlay: OverlayState, pin: Pin.Shortcut) {
    if (app.shortcuts.start(pin.appKey, pin.id)) {
        app.prefs.noteLaunch(pin.appKey)
    } else {
        // The home role may have gone elsewhere since the menu opened; that is not the app's doing.
        val why = if (app.shortcuts.available) "the app would not open this just now" else shortcutBlockedLine(ShortcutState.NotHome, null)
        val failed = MenuAction(pin.label, blocked = why) {}
        overlay.show(pin.label, listOfNotNull(failed, pinAction(app, pin).takeIf { app.prefs.isPinned(pin) }))
    }
}
