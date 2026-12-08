package io.github.xerootg.gemstone.contacts

import android.content.pm.ShortcutInfo
import android.os.Process
import android.os.SystemClock
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalDensity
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
import io.github.xerootg.gemstone.ui.RowPictureLarge
import io.github.xerootg.gemstone.ui.AllLines
import io.github.xerootg.gemstone.ui.gemUnits
import io.github.xerootg.gemstone.ui.rememberReturns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * How much of a picture an app's badge covers. It sits on the lower right corner, where the
 * phone's own conversation notifications put an app's mark on a person's picture, so it reads
 * as the same thing.
 */
private const val BadgeShare = 0.5f

/** The launcher entry of [pkg] in this profile, the one contacts and their apps live in; null when it has none. */
fun entryOf(apps: List<AppEntry>, pkg: String): AppEntry? =
    apps.firstOrNull { it.component.packageName == pkg && it.user == Process.myUserHandle() }

/**
 * A way to reach a contact through an app, one of their [methods], as a row on the contact's
 * page: its own words, its app's name and icon. A tap opens it; one that cannot be opened from
 * here is greyed with a line saying why, and a tap opens its menu instead. Holding it offers to
 * pin it to home, or to unpin it where it is already pinned, however it was pinned; one that
 * cannot be opened is not offered for pinning, as its pin could never open either.
 */
@Composable
fun MethodRow(app: GemApp, contact: Contact, method: AppMethod, methods: List<AppMethod>, modifier: Modifier) {
    val overlay = LocalOverlay.current
    val palette = LocalPalette.current
    val apps by app.apps.apps.collectAsState()
    val entry = entryOf(apps, method.pkg)
    val title = method.text.lowercase()
    val scope = rememberCoroutineScope()
    val menu: () -> Unit = {
        val pins = app.prefs.pins.toList()
        scope.launch {
            val pinned = app.contactApps.pinFor(method, methods, contact.id, pins)
            val reason = method.blocked?.let { MenuAction(title, blocked = it) {} }
            val pin = pinned ?: methodPin(contact.lookup, contact.name, method).takeIf { method.blocked == null }
            overlay.show(title, listOfNotNull(reason, pin?.let { pinAction(app, it) }))
        }
    }
    GemRow(
        title = title,
        modifier = modifier,
        detail = method.blocked ?: method.appName,
        detailLines = if (method.blocked != null) AllLines else 2,
        titleColor = if (method.blocked != null) palette.faint else Color.Unspecified,
        leading = entry?.takeIf { app.prefs.showIcons }?.let { { AppIcon(app.apps, it) } },
        onLongClick = menu,
        quick = true,
        onClick = { if (method.blocked != null) menu() else openMethod(app, overlay, methodPin(contact.lookup, contact.name, method), method, entry) },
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
 * opened stays, greyed, with a line saying why. A tap then asks for contacts access where that is
 * what is missing, looks again where the contacts could not be read or the app is turned off, and
 * otherwise offers to remove it, as a hold always does. A screen reader hears the name, the app and the line as words,
 * and what a tap will do.
 */
@Composable
fun MethodPinRow(app: GemApp, pin: Pin.Method, requestContacts: () -> Unit) {
    val overlay = LocalOverlay.current
    val palette = LocalPalette.current
    val apps by app.apps.apps.collectAsState()
    val returns = rememberReturns()
    // Null until the first look, and taken as usable until then. A tap's own look is kept here
    // too, so the row shows what the tap found rather than what was there before.
    var looked by remember(pin) { mutableStateOf<Looked?>(null) }
    LaunchedEffect(pin, apps, returns) { looked = Looked(app.contactApps.find(pin)) }
    val state = looked?.state
    val entry = entryOf(apps, pin.pkg)
    val appName = (entry?.label ?: pin.appName).lowercase()
    val title = "${pin.name} · $appName"
    val blocked = state?.let { methodLine(it, pin) }
    val words = (state as? MethodState.Ready)?.method?.text ?: pin.text
    val scope = rememberCoroutineScope()
    val menu = { overlay.show(title, listOf(MenuAction("unpin from home") { app.prefs.unpin(pin) })) }
    GemRow(
        title = title,
        detail = blocked ?: words,
        detailLines = if (blocked != null) AllLines else 2,
        titleColor = if (blocked != null) palette.faint else Color.Unspecified,
        leading = { Badged(RowPicture, { InitialTile(pin.name) }, entry?.takeIf { app.prefs.showIcons }?.let { { AppIcon(app.apps, it, gemUnits(RowPicture * BadgeShare)) } }) },
        onLongClick = menu,
        description = "${pin.name}, $appName, ${blocked ?: words}",
        clickLabel = when {
            blocked == null -> "open"
            state == MethodState.NoAccess -> "allow contacts access"
            state == MethodState.Unreadable || state == MethodState.AppOff -> "try again"
            else -> "show options"
        },
        onClick = {
            scope.launch {
                // Only a usable row looked up moments ago is opened as it was found; anything
                // else is looked up again first, as it may have changed or come back meanwhile.
                val ready = (looked?.takeIf { it.fresh }?.state as? MethodState.Ready)?.takeIf { it.method.blocked == null }
                val now = ready ?: app.contactApps.find(pin).also { looked = Looked(it) }
                val method = (now as? MethodState.Ready)?.method
                when {
                    method != null && method.blocked == null -> openMethod(app, overlay, pin, method, entry)
                    now == MethodState.NoAccess -> requestContacts()
                    // Neither says the pin is done with, so the tap's fresh look, now on the row,
                    // is all it does rather than offering removal.
                    now == MethodState.Unreadable || now == MethodState.AppOff -> Unit
                    else -> menu()
                }
            }
        },
    )
}

/** How long a look stays good enough to open from without looking again: a contact may sync meanwhile. */
private const val FreshMillis = 5_000L

/** Where a pin stood, and when that was found. */
private class Looked(val state: MethodState, private val at: Long = SystemClock.elapsedRealtime()) {
    val fresh get() = SystemClock.elapsedRealtime() - at < FreshMillis
}

/**
 * A conversation an app offers, as a row in the look of a person in an inbox: its own label and
 * picture with its app's icon on the picture's corner, and the app's name under it. A tap opens
 * it; holding offers to pin it.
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
        leading = { ConversationPicture(app, info, entry, RowPictureLarge) },
        pictureRow = true,
        quick = true,
        onLongClick = { overlay.show(label, listOf(pinAction(app, pin))) },
        onClick = { startShortcut(app, overlay, pin) },
    )
}

/**
 * A conversation's own picture, [size] units square, with its app's icon on the corner, or the
 * app's icon alone while it has none. Fetched again when any app changes its shortcuts, as a
 * conversation's picture may have changed with them.
 */
@Composable
fun ConversationPicture(app: GemApp, info: ShortcutInfo, entry: AppEntry?, size: Float = RowPicture) {
    val units = gemUnits(size)
    val px = with(LocalDensity.current) { units.roundToPx() }
    val changed by app.shortcuts.changed.collectAsState()
    val picture by produceState<ImageBitmap?>(null, info.id, info.`package`, px, changed) {
        value = withContext(Dispatchers.IO) { app.shortcuts.icon(info, px) }
    }
    val badge = entry?.takeIf { app.prefs.showIcons }
    val shown = picture
    if (shown == null) {
        badge?.let { AppIcon(app.apps, it, units) } ?: InitialTile(info.shortLabel?.toString().orEmpty(), size)
    } else {
        Badged(size, { Image(shown, contentDescription = null, modifier = Modifier.size(units)) }, badge?.let { { AppIcon(app.apps, it, gemUnits(size * BadgeShare)) } })
    }
}

/** A picture [size] units square with a smaller one, an app's icon, on its lower right corner. */
@Composable
private fun Badged(size: Float, picture: @Composable () -> Unit, badge: (@Composable () -> Unit)?) {
    Box(Modifier.size(gemUnits(size))) {
        picture()
        if (badge != null) Box(Modifier.align(Alignment.BottomEnd)) { badge() }
    }
}
