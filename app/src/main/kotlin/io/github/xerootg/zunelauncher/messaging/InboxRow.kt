package io.github.xerootg.zunelauncher.messaging

import io.github.xerootg.zunelauncher.ui.hangFrom
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.apps.AppIcon
import io.github.xerootg.zunelauncher.apps.launchApp
import io.github.xerootg.zunelauncher.data.AppEntry
import io.github.xerootg.zunelauncher.data.NotificationService
import io.github.xerootg.zunelauncher.motion.HoldState
import io.github.xerootg.zunelauncher.motion.ZuneMotion
import io.github.xerootg.zunelauncher.motion.rememberHold
import io.github.xerootg.zunelauncher.motion.zuneHold
import io.github.xerootg.zunelauncher.music.Place
import io.github.xerootg.zunelauncher.ui.RowText
import io.github.xerootg.zunelauncher.ui.brightenWith
import io.github.xerootg.zunelauncher.music.trackPlace
import io.github.xerootg.zunelauncher.ui.LocalPalette
import io.github.xerootg.zunelauncher.ui.MenuAction
import io.github.xerootg.zunelauncher.ui.OverlayState
import io.github.xerootg.zunelauncher.ui.ZuneType
import io.github.xerootg.zunelauncher.ui.zuneUnits

/** The app's name where a line needs it, and a stand-in when the app is gone. */
fun appName(entry: AppEntry?): String = entry?.label ?: "the app"

/** Who a conversation is with, as [who] names them; the app's name when no one is named. */
fun titleOf(who: String, entry: AppEntry?): String = who.ifEmpty { appName(entry) }

/**
 * Opens a conversation where it lives: what tapping its notification would open, or the app
 * itself when the notification is gone or leads nowhere.
 */
fun openIn(app: ZuneApp, conversation: Conversation?, entry: AppEntry?) {
    if (conversation != null && NotificationService.open(conversation.openKey)) {
        entry?.let { app.prefs.noteLaunch(it.key) }
        return
    }
    entry?.let { launchApp(app, it) }
}

/** The hold menu of a conversation. Mark as read stays in place, greyed, when the app does not offer it. */
fun showConversationMenu(app: ZuneApp, overlay: OverlayState, conversation: Conversation, entry: AppEntry?) {
    val name = appName(entry)
    overlay.show(
        titleOf(conversation.title, entry),
        listOf(
            MenuAction("open in $name") { openIn(app, conversation, entry) },
            MenuAction("mark as read", blocked = if (conversation.markReadKey == null) "only when $name offers it on its notification" else null) {
                conversation.markReadKey?.let { NotificationService.markRead(it, conversation.id, conversation.title) }
            },
        ),
    )
}

/**
 * The app's icon standing where a person's picture would. Held, a thin frame snaps on around
 * it and a soft highlight lights behind it.
 */
@Composable
fun AppPicture(app: ZuneApp, entry: AppEntry?, size: Dp, modifier: Modifier = Modifier, hold: HoldState? = null) {
    val palette = LocalPalette.current
    val label = entry?.label
    Box(
        modifier
            .size(size)
            .semantics { if (label != null) contentDescription = label }
            .drawBehind {
                val level = hold?.level ?: 0f
                if (level <= 0f) return@drawBehind
                // The highlight reaches well past the picture, about 88 units across for a 60-unit
                // one, and is not clipped to the row so it can spill over its edges.
                drawCircle(
                    Brush.radialGradient(listOf(palette.text.copy(alpha = 0.8f * level), Color.Transparent)),
                    radius = this.size.minDimension * 0.73f,
                )
                drawRect(palette.text.copy(alpha = level), style = Stroke(width = 1.5f))
            },
    ) {
        if (entry != null) {
            AppIcon(app.apps, entry, size)
        } else {
            Box(Modifier.size(size).background(palette.text.copy(alpha = 0.2f)))
        }
    }
}

/**
 * One conversation in the inbox, 64 units tall: the app's icon, who it is with, and the newest
 * message. Long text runs to the edge and is cut there. Held, it lights up sooner than library
 * rows do, and held on it opens its menu. [name] records where the name sits, for the
 * conversation's header to grow out of.
 */
@Composable
fun InboxRow(
    app: ZuneApp,
    conversation: Conversation,
    entry: AppEntry?,
    name: Place,
    modifier: Modifier = Modifier,
    onLongClick: () -> Unit,
    onClick: () -> Unit,
) {
    val palette = LocalPalette.current
    val hold = rememberHold(ZuneMotion.SocialHoldSelect)
    Box(modifier.fillMaxWidth().height(zuneUnits(64f)).zuneHold(hold, onLongClick, onClick)) {
        AppPicture(app, entry, zuneUnits(60f), Modifier.padding(start = zuneUnits(8f), top = zuneUnits(2f)), hold)
        // Only the text is cut at the right edge; the picture's highlight may reach past the row.
        // The cut starts a little left of the text so the name's glow is not sliced there.
        Box(Modifier.matchParentSize().padding(start = zuneUnits(68f)).clipToBounds()) {
            RowText(
                titleOf(conversation.title, entry),
                ZuneType.Song,
                palette.text,
                Modifier.padding(start = zuneUnits(8f)).hangFrom(8f, ZuneType.Song).trackPlace(name),
                glow = hold::level,
            )
            RowText(
                latestLine(conversation),
                ZuneType.Detail,
                palette.text,
                Modifier.padding(start = zuneUnits(8f)).hangFrom(33f, ZuneType.Detail).brightenWith(hold),
                glow = hold::level,
            )
        }
    }
}
