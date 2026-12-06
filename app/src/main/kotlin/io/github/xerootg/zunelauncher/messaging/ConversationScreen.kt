package io.github.xerootg.zunelauncher.messaging

import io.github.xerootg.zunelauncher.ui.AllLines
import io.github.xerootg.zunelauncher.ui.hangFrom
import androidx.compose.foundation.lazy.rememberLazyListState
import io.github.xerootg.zunelauncher.ui.scrollBar
import android.text.format.DateUtils
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import io.github.xerootg.zunelauncher.Screen
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.apps.launchApp
import io.github.xerootg.zunelauncher.data.AppEntry
import io.github.xerootg.zunelauncher.data.Message
import io.github.xerootg.zunelauncher.data.NotificationService
import io.github.xerootg.zunelauncher.data.ReplyResult
import io.github.xerootg.zunelauncher.motion.Moves
import io.github.xerootg.zunelauncher.motion.zuneMotion
import io.github.xerootg.zunelauncher.music.EmptyLine
import io.github.xerootg.zunelauncher.ui.Hairline
import io.github.xerootg.zunelauncher.ui.LocalPalette
import io.github.xerootg.zunelauncher.ui.PageHeader
import io.github.xerootg.zunelauncher.ui.ZuneIcon
import io.github.xerootg.zunelauncher.ui.ZuneRow
import io.github.xerootg.zunelauncher.ui.ZuneText
import io.github.xerootg.zunelauncher.ui.ZuneTextBox
import io.github.xerootg.zunelauncher.ui.ZuneType
import io.github.xerootg.zunelauncher.ui.ZuneWideButton
import io.github.xerootg.zunelauncher.ui.zuneUnits
import io.github.xerootg.zunelauncher.ui.onCanvas

/**
 * One conversation: who it is with and in which app, then the messages its notification
 * carries, oldest first. Under them, a box to reply in when the app put a reply action on the
 * notification, a row that opens the conversation in the app, and mark as read. When the
 * notification goes away, or comes back for someone else, the page says it has gone, keeps what
 * it last showed, dimmed, and offers the app.
 */
@Composable
fun ConversationScreen(app: ZuneApp, screen: Screen.Conversation) {
    val inbox = rememberInbox(app)
    val live = stillOpenFor(inbox.find(screen.id), screen.who)
    // What the page last showed, so a notification that goes away does not blank it.
    var last by remember { mutableStateOf(live) }
    LaunchedEffect(live) { if (live != null) last = live }
    val shown = live ?: last
    val entry = inbox.app(screen.owner)
    val name = appName(entry)
    // Held here, not in the list, so scrolling the box away does not lose what was typed; and
    // only in memory, never in saved state.
    var draft by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf<String?>(null) }
    var readProblem by remember { mutableStateOf<String?>(null) }

    Box(Modifier.fillMaxSize()) {
        PageHeader(titleOf(screen.who, entry).lowercase())
        WithLine(app, entry, titleOf(shown?.title ?: screen.who, entry), shown?.group == true, Modifier.padding(top = zuneUnits(74f)).zuneMotion(Moves.Content))
        // Every item is keyed, so a message arriving above the reply box moves the box instead of
        // rebuilding it, which would close the keyboard in the middle of typing.
        val list = rememberLazyListState()
        LazyColumn(
            Modifier.fillMaxSize().padding(top = zuneUnits(140f)).imePadding().zuneMotion(Moves.Content).scrollBar(list),
            list,
            contentPadding = PaddingValues(top = zuneUnits(16f), bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()),
        ) {
            if (live == null) {
                item(key = "gone") { EmptyLine("the notification has gone: nothing newer shows here and replies have stopped") }
                item(key = "openApp") {
                    ZuneRow(
                        title = "open $name",
                        modifier = Modifier.padding(top = zuneUnits(8f)),
                        enabled = entry != null,
                        detail = if (entry == null) "the app is no longer installed" else null,
                        detailLines = AllLines,
                        onClick = { entry?.let { launchApp(app, it) } },
                    )
                }
            }
            val conversation = shown ?: return@LazyColumn
            val keys = messageKeys(conversation.messages)
            itemsIndexed(conversation.messages, key = { index, _ -> keys[index] }, contentType = { _, _ -> "message" }) { index, message ->
                MessageBlock(message, conversation.group, faded = live == null, gapBelow = index < conversation.messages.lastIndex)
            }
            item(key = "line") { Hairline(Modifier.padding(vertical = zuneUnits(10f))) }
            if (live == null) {
                // The box went with the notification; what was typed stays readable and can be
                // copied into the app, but there is nothing to send it with here.
                if (draft.isNotBlank()) item(key = "draft") { UnsentDraft(draft, name) }
                return@LazyColumn
            }
            item(key = "reply") {
                val key = live.replyKey
                if (key == null) {
                    Note("$name does not offer replies on its notification; open it to reply")
                } else {
                    Reply(draft, { draft = it; problem = null }, name, problem) {
                        val text = draft
                        if (text.isBlank()) return@Reply
                        // Cleared before sending, so a second tap finds nothing to send.
                        draft = ""
                        // The page's own identity goes with the send, so the service can refuse
                        // when the app has since moved this notification onto someone else.
                        problem = when (NotificationService.reply(key, screen.id, screen.who, text)) {
                            ReplyResult.Sent -> null
                            ReplyResult.Gone -> "not sent: the notification has gone. open $name to reply"
                            ReplyResult.Failed -> "not sent: $name did not take the reply. open it to reply"
                        }
                        // Not sent: give the words back, to send again by hand or to copy.
                        if (problem != null) draft = text
                    }
                }
            }
            item(key = "open") { ZuneRow("open in $name", onClick = { openIn(app, live, entry) }) }
            item(key = "read") {
                Column {
                    val key = live.markReadKey
                    ZuneRow(
                        title = "mark as read",
                        enabled = key != null,
                        detail = if (key == null) "only when $name offers it on its notification" else null,
                        detailLines = AllLines,
                        onClick = {
                            readProblem = when (key?.let { NotificationService.markRead(it, screen.id, screen.who) }) {
                                ReplyResult.Gone -> "not marked as read: the notification has gone. open $name to read it there"
                                ReplyResult.Failed -> "not marked as read: $name did not take it. open it to read it there"
                                else -> null
                            }
                        },
                    )
                    readProblem?.let { Note(it) }
                }
            }
        }
    }
}

/** Who the conversation is with, and in which app, 64 units tall under the header. */
@Composable
private fun WithLine(app: ZuneApp, entry: AppEntry?, title: String, group: Boolean, modifier: Modifier) {
    val palette = LocalPalette.current
    Box(modifier.fillMaxWidth().height(zuneUnits(64f))) {
        AppPicture(app, entry, zuneUnits(48f), modifier = Modifier.padding(start = zuneUnits(8f), top = zuneUnits(8f)))
        ZuneText(title, ZuneType.Song, Modifier.padding(start = zuneUnits(68f)).hangFrom(10f, ZuneType.Song))
        ZuneText(
            if (group) "${appName(entry)} · group" else appName(entry),
            ZuneType.Detail,
            Modifier.padding(start = zuneUnits(68f)).hangFrom(35f, ZuneType.Detail),
            color = palette.text.copy(alpha = 0.6f),
        )
    }
}

/**
 * One message: who wrote it where that matters, when, and its text in full. [gapBelow] spaces
 * it from the next message; the last one leaves the spacing to the line under the messages.
 */
@Composable
private fun MessageBlock(message: Message, group: Boolean, faded: Boolean, gapBelow: Boolean) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val today = DateUtils.isToday(message.time)
    val flags = DateUtils.FORMAT_SHOW_TIME or if (today) 0 else DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH
    val time = DateUtils.formatDateTime(context, message.time, flags).lowercase()
    Column(
        Modifier
            .padding(start = zuneUnits(8f), end = zuneUnits(8f), bottom = zuneUnits(if (gapBelow) 12f else 0f))
            .graphicsLayer { alpha = if (faded) 0.4f else 1f },
    ) {
        // Who and when take an 18-unit slot, placed by their baseline.
        Row(Modifier.height(zuneUnits(DateSlot))) {
            senderLabel(message, group)?.let {
                ZuneText("$it  ", ZuneType.Note, Modifier.hangFrom(0f, ZuneType.Note), color = palette.text.copy(alpha = 0.6f))
            }
            ZuneText(time, ZuneType.Line, Modifier.hangFrom(0f, ZuneType.Line), color = palette.text.copy(alpha = 0.4f))
        }
        BasicText(message.text, style = ZuneType.Message.copy(color = palette.text).onCanvas())
    }
}

/** The height of a message's line of who and when, in units. */
private const val DateSlot = 18f

/** The reply box and the send control under it. Send stays dim and does nothing while the box is empty. */
@Composable
private fun Reply(draft: String, onDraft: (String) -> Unit, appName: String, problem: String?, onSend: () -> Unit) {
    Column {
        ZuneTextBox(draft, onDraft, prompt = "reply in $appName")
        if (problem != null) Note(problem)
        Spacer(Modifier.height(zuneUnits(8f)))
        ZuneWideButton(ZuneIcon.Send, "send", enabled = draft.isNotBlank(), onClick = onSend)
    }
}

/** Words typed but not sent, read-only and selectable so they can be copied into the app. */
@Composable
private fun UnsentDraft(draft: String, appName: String) {
    Column {
        Note("not sent. your words, to copy into $appName:")
        SelectionContainer(Modifier.padding(horizontal = zuneUnits(8f))) {
            BasicText(draft, style = ZuneType.Message.copy(color = LocalPalette.current.text).onCanvas())
        }
    }
}

@Composable
private fun Note(text: String) {
    ZuneText(
        text,
        ZuneType.Detail,
        Modifier.padding(horizontal = zuneUnits(8f)).hangFrom(8f, ZuneType.Detail).padding(bottom = zuneUnits(8f)),
        color = LocalPalette.current.dim,
        maxLines = 4,
    )
}
