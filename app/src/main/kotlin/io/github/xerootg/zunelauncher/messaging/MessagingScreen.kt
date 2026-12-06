package io.github.xerootg.zunelauncher.messaging

import io.github.xerootg.zunelauncher.ui.AllLines
import io.github.xerootg.zunelauncher.ui.scrollBar
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import io.github.xerootg.zunelauncher.Screen
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.apps.AppListRow
import io.github.xerootg.zunelauncher.data.NotificationService
import io.github.xerootg.zunelauncher.motion.HeroOrigin
import io.github.xerootg.zunelauncher.motion.HoldTiming
import io.github.xerootg.zunelauncher.motion.ZuneMotion
import io.github.xerootg.zunelauncher.motion.zuneItem
import io.github.xerootg.zunelauncher.music.EmptyLine
import io.github.xerootg.zunelauncher.music.rememberPlace
import io.github.xerootg.zunelauncher.ui.LocalOverlay
import io.github.xerootg.zunelauncher.ui.SocialStripMoves
import io.github.xerootg.zunelauncher.ui.ZunePivot
import io.github.xerootg.zunelauncher.ui.ZuneRow
import io.github.xerootg.zunelauncher.ui.ZuneScreen
import io.github.xerootg.zunelauncher.ui.zuneUnits

private const val NothingNew = "nothing new. a conversation shows here only while its notification is up; this page keeps no history"

/**
 * The messaging page, a twist of two sections. "new" lists the conversations the chosen apps
 * have notifications up for, newest first: an inbox of what is new, built only from those
 * notifications. "apps" lists the chosen apps themselves, and works without notification access.
 */
@Composable
fun MessagingScreen(app: ZuneApp, open: (Screen, HeroOrigin?) -> Unit) {
    val inbox = rememberInbox(app)
    ZuneScreen("messaging", contentTop = 65f, contentRise = 84f) {
        ZunePivot(listOf("new", "apps"), stripMoves = SocialStripMoves) { page ->
            if (page == 0) NewSection(app, inbox, open) else AppsSection(app, inbox, open)
        }
    }
}

@Composable
private fun NewSection(app: ZuneApp, inbox: Inbox, open: (Screen, HeroOrigin?) -> Unit) {
    val context = LocalContext.current
    val overlay = LocalOverlay.current
    val state = rememberLazyListState()
    // Inbox rows answer a hold sooner than library rows; the app rows under "apps" keep the
    // library pace that their press look is built for.
    HoldTiming(ZuneMotion.SocialHoldMenu) {
        LazyColumn(Modifier.fillMaxSize().scrollBar(state), state, contentPadding = WindowInsets.navigationBars.asPaddingValues()) {
            when {
                !inbox.access -> item {
                    ZuneRow(
                        title = "allow notification access",
                        modifier = Modifier.padding(top = zuneUnits(16f)).zuneItem(1),
                        detail = "then new conversations from your chosen apps show here, with replies where an app offers them",
                        detailLines = AllLines,
                        onClick = { openNotificationAccess(context) },
                    )
                }
                !inbox.connected -> item {
                    ZuneRow(
                        title = "waiting for the system",
                        modifier = Modifier.padding(top = zuneUnits(16f)).zuneItem(1),
                        detail = "access is allowed, but the system has not started reading notifications yet. tap to ask it again",
                        detailLines = AllLines,
                        onClick = { requestListenerRebind(context) },
                    )
                }
                // After the list's own gap, as every list's first line is.
                inbox.chosen.isEmpty() -> item { EmptyLine("no messaging apps chosen yet. choose them under apps", Modifier.padding(top = zuneUnits(16f))) }
                inbox.conversations.isEmpty() -> item { EmptyLine(NothingNew, Modifier.padding(top = zuneUnits(16f))) }
                else -> {
                    item { Spacer(Modifier.height(zuneUnits(16f))) }
                    itemsIndexed(inbox.conversations, key = { _, it -> it.id }) { index, conversation ->
                        val entry = inbox.app(conversation.owner)
                        val name = rememberPlace()
                        InboxRow(
                            app = app,
                            conversation = conversation,
                            entry = entry,
                            name = name,
                            modifier = Modifier.zuneItem { index - state.firstVisibleItemIndex + 1 },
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
private fun AppsSection(app: ZuneApp, inbox: Inbox, open: (Screen, HeroOrigin?) -> Unit) {
    val notes by NotificationService.notes.collectAsState()
    val chosen = inbox.chosenApps
    val list = rememberLazyListState()
    LazyColumn(
        Modifier.fillMaxSize().scrollBar(list),
        list,
        contentPadding = PaddingValues(top = zuneUnits(16f), bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()),
    ) {
        item {
            ZuneRow(
                title = "choose apps",
                modifier = Modifier.zuneItem(1),
                detail = chooserLine(inbox.saved, chosen.map { it.label }),
                onClick = { open(Screen.MessagingApps, null) },
            )
        }
        itemsIndexed(chosen, key = { _, it -> it.owner }) { index, entry ->
            AppListRow(app, entry, notes[entry.owner], Modifier.zuneItem(index + 2), opensNotification = false, largeIcon = true)
        }
    }
}
