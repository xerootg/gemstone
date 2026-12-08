package io.github.xerootg.gemstone.apps

import android.content.pm.ShortcutInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.contacts.ConversationPicture
import io.github.xerootg.gemstone.data.AppEntry
import io.github.xerootg.gemstone.data.Conversations
import io.github.xerootg.gemstone.data.Pin
import io.github.xerootg.gemstone.ui.AllLines
import io.github.xerootg.gemstone.ui.LocalOverlay
import io.github.xerootg.gemstone.ui.LocalPalette
import io.github.xerootg.gemstone.ui.GemRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The pinned shortcuts as the apps have them now: whether they can be read at all, and each by
 * pin, a failure where its profile could not be read. A pin added since the look is taken as
 * usable until the next one.
 */
class PinnedShortcuts(val home: Boolean, private val found: Map<String, Result<ShortcutInfo?>>) {
    fun of(pin: Pin.Shortcut): ShortcutInfo? = found[pin.identity]?.getOrNull()

    fun state(pin: Pin.Shortcut): ShortcutState {
        val looked = found[pin.identity] ?: return ShortcutState.Ready
        val info = looked.getOrNull()
        return shortcutState(home, looked.isSuccess, info != null, info?.isEnabled == true)
    }
}

/**
 * Looks the pinned shortcuts up off the main thread, again whenever an app changes its
 * shortcuts and whenever the launcher comes back to the front (it may have become, or stopped
 * being, the home app meanwhile). Null until the first look.
 */
@Composable
fun rememberPinnedShortcuts(app: GemApp, pins: List<Pin.Shortcut>): PinnedShortcuts? {
    val changed by app.shortcuts.changed.collectAsState()
    var resumes by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        resumes++
        onPauseOrDispose { }
    }
    val looked by produceState<PinnedShortcuts?>(null, pins, changed, resumes) {
        // With nothing pinned there is nothing to look up, and no reason to redraw the list.
        if (pins.isEmpty()) return@produceState
        value = withContext(Dispatchers.IO) { PinnedShortcuts(app.shortcuts.available, pins.associate { it.identity to app.shortcuts.find(it) }) }
    }
    return looked
}

/**
 * A pinned shortcut on the quick list: its label and its app's name, starting the shortcut on a
 * tap. A conversation shows its own picture. One that cannot be started stays in place, greyed,
 * with a line saying why; a tap or hold then offers to remove it. Until the first look it is taken as usable.
 */
@Composable
fun ShortcutPinRow(app: GemApp, pin: Pin.Shortcut, entry: AppEntry?, looked: PinnedShortcuts?) {
    val overlay = LocalOverlay.current
    val palette = LocalPalette.current
    val info = looked?.of(pin)
    val label = info?.shortLabel?.toString()?.takeIf { it.isNotBlank() } ?: pin.label
    val blocked = shortcutBlockedLine(looked?.state(pin) ?: ShortcutState.Ready, entry?.label)
    val menu = { overlay.show(label, listOf(pinAction(app, pin))) }
    GemRow(
        title = label,
        detail = blocked ?: entry?.label,
        detailLines = if (blocked != null) AllLines else 2,
        titleColor = if (blocked != null) palette.faint else Color.Unspecified,
        leading = when {
            // A conversation shows its own picture, with its app's icon on the corner.
            info != null && Conversations.isConversation(info) -> ({ ConversationPicture(app, info, entry) })
            app.prefs.showIcons && entry != null -> ({ AppIcon(app.apps, entry) })
            else -> null
        },
        onLongClick = menu,
        onClick = { if (blocked != null) menu() else startShortcut(app, overlay, pin) },
    )
}
