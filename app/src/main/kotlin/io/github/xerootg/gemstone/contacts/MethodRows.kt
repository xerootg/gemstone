package io.github.xerootg.gemstone.contacts

import android.content.pm.ShortcutInfo
import android.os.Process
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.apps.AppIcon
import io.github.xerootg.gemstone.apps.pinAction
import io.github.xerootg.gemstone.apps.startShortcut
import io.github.xerootg.gemstone.data.Contact
import io.github.xerootg.gemstone.data.AppEntry
import io.github.xerootg.gemstone.data.Pin
import io.github.xerootg.gemstone.home.InitialTile
import io.github.xerootg.gemstone.ui.GemRow
import io.github.xerootg.gemstone.ui.LocalOverlay
import io.github.xerootg.gemstone.ui.LocalPalette
import io.github.xerootg.gemstone.ui.MenuAction
import io.github.xerootg.gemstone.ui.OverlayState
import io.github.xerootg.gemstone.ui.RowPicture
import io.github.xerootg.gemstone.ui.gemUnits
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** How much of a row's picture an app's badge covers, at its lower right corner. */
private const val BadgeShare = 0.5f

/** The launcher entry of [pkg] in this profile, the one contacts and their apps live in; null when it has none. */
fun entryOf(apps: List<AppEntry>, pkg: String): AppEntry? =
    apps.firstOrNull { it.component.packageName == pkg && it.user == Process.myUserHandle() }

/**
 * A way to reach a contact through an app, as a row on the contact's page: its own words, its
 * app's name and icon. A tap opens it; one that cannot be opened from here is greyed with a line
 * saying why, and a tap opens its menu instead. Holding it offers to pin it to home.
 */
@Composable
fun MethodRow(app: GemApp, contact: Contact, method: AppMethod, modifier: Modifier) {
    val overlay = LocalOverlay.current
    val palette = LocalPalette.current
    val apps by app.apps.apps.collectAsState()
    val entry = entryOf(apps, method.pkg)
    val pin = methodPin(contact.lookup, contact.name, method)
    val title = method.text.lowercase()
    val menu = { overlay.show(title, listOf(pinAction(app, pin))) }
    GemRow(
        title = title,
        modifier = modifier,
        detail = method.blocked ?: method.appName,
        titleColor = if (method.blocked != null) palette.faint else Color.Unspecified,
        leading = entry?.let { { AppIcon(app.apps, it) } },
        onLongClick = menu,
        onClick = { if (method.blocked != null) menu() else openMethod(app, overlay, pin, method, entry) },
    )
}

/**
 * Opens [method] on the owner's tap. One its app will not take opens a menu saying so, in
 * place of a tap that seems to do nothing, with the choice to unpin it.
 */
fun openMethod(app: GemApp, overlay: OverlayState, pin: Pin.Method, method: AppMethod, entry: AppEntry?) {
    if (app.contactApps.open(method)) {
        entry?.let { app.prefs.noteLaunch(it.key) }
    } else {
        val failed = MenuAction(method.text.lowercase(), blocked = "${method.appName} would not open this just now") {}
        overlay.show(pin.name, listOfNotNull(failed, pinAction(app, pin).takeIf { app.prefs.isPinned(pin) }))
    }
}

/**
 * A pinned way to reach someone on the quick list: the person's name and the app ("ana · signal"),
 * the row's own words under it, the person's initial with the app's icon on its corner. Looked up
 * afresh whenever the launcher comes back to the front or the apps change; one that cannot be
 * opened stays, greyed, with a line saying why, and a tap or hold offers to remove it.
 */
@Composable
fun MethodPinRow(app: GemApp, pin: Pin.Method) {
    val overlay = LocalOverlay.current
    val palette = LocalPalette.current
    val apps by app.apps.apps.collectAsState()
    var resumes by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        resumes++
        onPauseOrDispose { }
    }
    // Null until the first look, and taken as usable until then.
    val state by produceState<MethodState?>(null, pin, apps, resumes) { value = app.contactApps.find(pin) }
    val entry = entryOf(apps, pin.pkg)
    val appName = (entry?.label ?: pin.appName).lowercase()
    val title = "${pin.name} · $appName"
    val blocked = state?.let { methodLine(it, pin) }
    val ready = (state as? MethodState.Ready)?.method
    val scope = rememberCoroutineScope()
    val menu = { overlay.show(title, listOf(MenuAction("unpin from home") { app.prefs.unpin(pin) })) }
    GemRow(
        title = title,
        detail = blocked ?: (ready?.text ?: pin.text),
        titleColor = if (blocked != null) palette.faint else Color.Unspecified,
        leading = { Badged({ InitialTile(pin.name) }, entry?.takeIf { app.prefs.showIcons }?.let { { AppIcon(app.apps, it, gemUnits(RowPicture * BadgeShare)) } }) },
        onLongClick = menu,
        onClick = {
            // A tap before the first look has ended looks it up itself.
            scope.launch {
                val now = state ?: app.contactApps.find(pin)
                val method = (now as? MethodState.Ready)?.method
                if (method != null && method.blocked == null) openMethod(app, overlay, pin, method, entry) else menu()
            }
        },
    )
}

/**
 * A conversation an app offers, as a row: its own label and picture with its app's icon on the
 * picture's corner, and the app's name under it. A tap opens it; holding offers to pin it.
 */
@Composable
fun ConversationRow(app: GemApp, entry: AppEntry, info: ShortcutInfo, modifier: Modifier = Modifier, showApp: Boolean = true) {
    val overlay = LocalOverlay.current
    val label = info.shortLabel?.toString()?.takeIf { it.isNotBlank() } ?: return
    val pin = Pin.Shortcut(entry.key, info.id, label)
    GemRow(
        title = label,
        modifier = modifier,
        detail = if (showApp) entry.label else info.longLabel?.toString()?.takeIf { it.isNotBlank() && it != label },
        leading = { ConversationPicture(app, info, entry) },
        onLongClick = { overlay.show(label, listOf(pinAction(app, pin))) },
        onClick = { startShortcut(app, overlay, pin) },
    )
}

/** A conversation's own picture with its app's icon on the corner, or the app's icon alone while it has none. */
@Composable
fun ConversationPicture(app: GemApp, info: ShortcutInfo, entry: AppEntry?) {
    val size = gemUnits(RowPicture)
    val px = with(LocalDensity.current) { size.roundToPx() }
    val picture by produceState<ImageBitmap?>(null, info.id, info.`package`, px) {
        value = withContext(Dispatchers.IO) { app.shortcuts.icon(info, px) }
    }
    val badge = entry?.takeIf { app.prefs.showIcons }
    val shown = picture
    if (shown == null) {
        badge?.let { AppIcon(app.apps, it) } ?: InitialTile(info.shortLabel?.toString().orEmpty())
    } else {
        Badged({ Image(shown, contentDescription = null, modifier = Modifier.size(size)) }, badge?.let { { AppIcon(app.apps, it, gemUnits(RowPicture * BadgeShare)) } })
    }
}

/** A row's picture with a smaller one, an app's icon, on its lower right corner. */
@Composable
private fun Badged(picture: @Composable () -> Unit, badge: (@Composable () -> Unit)?) {
    Box(Modifier.size(gemUnits(RowPicture))) {
        picture()
        if (badge != null) Box(Modifier.align(Alignment.BottomEnd)) { badge() }
    }
}
