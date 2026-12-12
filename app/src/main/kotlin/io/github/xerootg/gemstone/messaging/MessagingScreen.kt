package io.github.xerootg.gemstone.messaging

import io.github.xerootg.gemstone.ui.AllLines
import io.github.xerootg.gemstone.ui.scrollBar
import android.os.Process
import android.os.SystemClock
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import io.github.xerootg.gemstone.Screen
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.apps.AppListRow
import io.github.xerootg.gemstone.data.NotificationService
import io.github.xerootg.gemstone.motion.HeroOrigin
import io.github.xerootg.gemstone.motion.HoldTiming
import io.github.xerootg.gemstone.motion.GemMotion
import io.github.xerootg.gemstone.music.EmptyLine
import io.github.xerootg.gemstone.music.rememberPlace
import io.github.xerootg.gemstone.ui.LocalOverlay
import io.github.xerootg.gemstone.ui.GemPivot
import io.github.xerootg.gemstone.ui.GemRow
import io.github.xerootg.gemstone.ui.GemScreen
import io.github.xerootg.gemstone.ui.gemUnits
import kotlinx.coroutines.delay

private const val NothingNew = "nothing new. a conversation shows here only while its notification is up; this page keeps no history"

/**
 * The messaging page, a twist of two sections. "new" lists the conversations the chosen apps
 * have notifications up for, newest first: an inbox of what is new, built only from those
 * notifications. "apps" lists the chosen apps themselves, and works without notification access.
 */
@Composable
fun MessagingScreen(app: GemApp, open: (Screen, HeroOrigin?) -> Unit) {
    val inbox = rememberInbox(app)
    GemScreen("messaging", contentTop = 65f) {
        GemPivot(listOf("new", "apps")) { page ->
            if (page == 0) NewSection(app, inbox, open) else AppsSection(app, inbox, open)
        }
    }
}

/** How long, in frames, the inbox waits for the listener before saying it is not running. */
private const val ListenerGrace = 60

@Composable
private fun NewSection(app: GemApp, inbox: Inbox, open: (Screen, HeroOrigin?) -> Unit) {
    val context = LocalContext.current
    val overlay = LocalOverlay.current
    val state = rememberLazyListState()
    // Just after the launcher starts the system takes a moment to connect the listener, so for
    // the first second of the process nothing shows rather than a line that flashes and goes.
    // Counted from the process start, so a later visit with the listener down says so at once.
    val left = GemMotion.frames(ListenerGrace).toLong() - (SystemClock.uptimeMillis() - Process.getStartUptimeMillis())
    var patient by remember { mutableStateOf(left <= 0) }
    LaunchedEffect(Unit) {
        if (left > 0) delay(left)
        patient = true
    }
    // Inbox rows answer a hold sooner than library rows; the app rows under "apps" keep the
    // library pace that their press look is built for.
    HoldTiming(GemMotion.SocialHoldMenu) {
        LazyColumn(Modifier.fillMaxSize().scrollBar(state), state, contentPadding = WindowInsets.navigationBars.asPaddingValues()) {
            when {
                !inbox.access -> item {
                    GemRow(
                        title = "allow notification access",
                        modifier = Modifier.padding(top = gemUnits(16f)),
                        detail = "then new conversations from your chosen apps show here, with replies where an app offers them",
                        detailLines = AllLines,
                        onClick = { openNotificationAccess(context) },
                    )
                }
                !inbox.connected -> if (patient) item {
                    GemRow(
                        title = "waiting for the system",
                        modifier = Modifier.padding(top = gemUnits(16f)),
                        detail = "access is allowed, but the system has not started reading notifications yet. tap to ask it again",
                        detailLines = AllLines,
                        onClick = { requestListenerRebind(context) },
                    )
                }
                // After the list's own gap, as every list's first line is.
                inbox.chosen.isEmpty() -> item { EmptyLine("no messaging apps chosen yet. choose them under apps", Modifier.padding(top = gemUnits(16f))) }
                inbox.conversations.isEmpty() -> item { EmptyLine(NothingNew, Modifier.padding(top = gemUnits(16f))) }
                else -> {
                    item { Spacer(Modifier.height(gemUnits(16f))) }
                    items(inbox.conversations, key = { it.id }) { conversation ->
                        val entry = inbox.app(conversation.owner)
                        val name = rememberPlace()
                        InboxRow(
                            app = app,
                            conversation = conversation,
                            entry = entry,
                            name = name,
                            onLongClick = { showConversationMenu(app, overlay, conversation, entry) },
                            onClick = {
                                open(
                                    Screen.Conversation(conversation.id, conversation.title, conversation.owner),
                                    HeroOrigin(conversation.id, name.rect),
                                )
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AppsSection(app: GemApp, inbox: Inbox, open: (Screen, HeroOrigin?) -> Unit) {
    val notes by NotificationService.notes.collectAsState()
    val chosen = inbox.chosenApps
    val list = rememberLazyListState()
    LazyColumn(
        Modifier.fillMaxSize().scrollBar(list),
        list,
        contentPadding = PaddingValues(top = gemUnits(16f), bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()),
    ) {
        item {
            GemRow(
                title = "choose apps",
                detail = chooserLine(inbox.saved, chosen.map { it.label }),
                onClick = { open(Screen.MessagingApps, null) },
            )
        }
        items(chosen, key = { it.owner }) { entry ->
            AppListRow(app, entry, notes[entry.owner], opensNotification = false, largeIcon = true)
        }
    }
}
