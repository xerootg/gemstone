package io.github.xerootg.gemstone.messaging

import io.github.xerootg.gemstone.ui.AllLines
import io.github.xerootg.gemstone.ui.hangFrom
import androidx.compose.foundation.lazy.rememberLazyListState
import io.github.xerootg.gemstone.ui.scrollBar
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
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.ime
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
import io.github.xerootg.gemstone.Screen
import io.github.xerootg.gemstone.calendar.TimeSetting
import io.github.xerootg.gemstone.calendar.rememberNow
import io.github.xerootg.gemstone.calendar.rememberTimeSetting
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.apps.launchApp
import io.github.xerootg.gemstone.data.AppEntry
import io.github.xerootg.gemstone.data.Message
import io.github.xerootg.gemstone.data.NotificationService
import io.github.xerootg.gemstone.data.ReplyResult
import io.github.xerootg.gemstone.music.EmptyLine
import io.github.xerootg.gemstone.ui.Hairline
import io.github.xerootg.gemstone.ui.LocalPalette
import io.github.xerootg.gemstone.ui.PageHeader
import io.github.xerootg.gemstone.ui.GemIcon
import io.github.xerootg.gemstone.ui.GemRow
import io.github.xerootg.gemstone.ui.GemText
import io.github.xerootg.gemstone.ui.GemTextBox
import io.github.xerootg.gemstone.ui.GemType
import io.github.xerootg.gemstone.ui.GemWideButton
import io.github.xerootg.gemstone.ui.gemUnits
import io.github.xerootg.gemstone.ui.onCanvas
import io.github.xerootg.gemstone.motion.gemHeader
import io.github.xerootg.gemstone.motion.gemContent

/**
 * One conversation: who it is with and in which app, then the messages its notification
 * carries, oldest first. Under them, a box to reply in when the app put a reply action on the
 * notification, a row that opens the conversation in the app, and mark as read. When the
 * notification goes away, or comes back for someone else, the page says it has gone, keeps what
 * it last showed, dimmed, and offers the app.
 */
@Composable
fun ConversationScreen(app: GemApp, screen: Screen.Conversation) {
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
        WithLine(app, entry, titleOf(shown?.title ?: screen.who, entry), shown?.group == true, Modifier.padding(top = gemUnits(74f)).gemHeader())
        // Every item is keyed, so a message arriving above the reply box moves the box instead of
        // rebuilding it, which would close the keyboard in the middle of typing.
        val list = rememberLazyListState()
        // Read once for the whole list: the minute, so midnight turns today's times into dates, and
        // the zone and 12/24-hour choice, so changing either in the system's settings shows at once.
        val now = rememberNow()
        val clock = rememberTimeSetting(now)
        // The keyboard's room already covers the navigation bar, so the bar's room is left out
        // while the keyboard is up rather than added under it.
        LazyColumn(
            Modifier.fillMaxSize().padding(top = gemUnits(140f)).imePadding().gemContent().scrollBar(list),
            list,
            contentPadding = PaddingValues(top = gemUnits(16f), bottom = WindowInsets.navigationBars.exclude(WindowInsets.ime).asPaddingValues().calculateBottomPadding()),
        ) {
            if (live == null) {
                item(key = "gone") { EmptyLine("the notification has gone: nothing newer shows here and replies have stopped") }
                item(key = "openApp") {
                    GemRow(
                        title = "open $name",
                        modifier = Modifier.padding(top = gemUnits(8f)),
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
                MessageBlock(message, conversation.group, now, clock, faded = live == null, gapBelow = index < conversation.messages.lastIndex)
            }
            item(key = "line") { Hairline(Modifier.padding(vertical = gemUnits(10f))) }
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
            item(key = "open") { GemRow("open in $name", onClick = { openIn(app, live, entry) }) }
            item(key = "read") {
                Column {
                    val key = live.markReadKey
                    GemRow(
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
private fun WithLine(app: GemApp, entry: AppEntry?, title: String, group: Boolean, modifier: Modifier) {
    val palette = LocalPalette.current
    Box(modifier.fillMaxWidth().height(gemUnits(64f))) {
        AppPicture(app, entry, gemUnits(48f), modifier = Modifier.padding(start = gemUnits(8f), top = gemUnits(8f)))
        GemText(title, GemType.Song, Modifier.padding(start = gemUnits(68f)).hangFrom(10f, GemType.Song))
        GemText(
            if (group) "${appName(entry)} · group" else appName(entry),
            GemType.Detail,
            Modifier.padding(start = gemUnits(68f)).hangFrom(35f, GemType.Detail),
            color = palette.text.copy(alpha = 0.6f),
        )
    }
}

/**
 * One message: who wrote it where that matters, when, and its text in full. [now] and [clock]
 * are the minute and the phone's time setting its time is shown for. [gapBelow] spaces it from
 * the next message; the last one leaves the spacing to the line under the messages.
 */
@Composable
private fun MessageBlock(message: Message, group: Boolean, now: Long, clock: TimeSetting, faded: Boolean, gapBelow: Boolean) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    // Worked out once per message rather than on every pass, as typing above it recomposes the list;
    // again when midnight makes a message of today one of yesterday, which then shows its date, or
    // when the zone or the 12/24-hour choice changes.
    val today = remember(message.time, now, clock) { DateUtils.isToday(message.time) }
    val time = remember(message.time, today, clock) {
        val flags = DateUtils.FORMAT_SHOW_TIME or if (today) 0 else DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH
        DateUtils.formatDateTime(context, message.time, flags).lowercase()
    }
    Column(
        Modifier
            .padding(start = gemUnits(8f), end = gemUnits(8f), bottom = gemUnits(if (gapBelow) 12f else 0f))
            .graphicsLayer { alpha = if (faded) 0.4f else 1f },
    ) {
        // Who and when take an 18-unit slot, placed by their baseline.
        Row(Modifier.height(gemUnits(DateSlot))) {
            senderLabel(message, group)?.let {
                GemText("$it  ", GemType.Note, Modifier.hangFrom(0f, GemType.Note), color = palette.text.copy(alpha = 0.6f))
            }
            GemText(time, GemType.Line, Modifier.hangFrom(0f, GemType.Line), color = palette.text.copy(alpha = 0.4f))
        }
        BasicText(message.text, style = GemType.Message.copy(color = palette.text).onCanvas())
    }
}

/** The height of a message's line of who and when, in units. */
private const val DateSlot = 18f

/** The reply box and the send control under it. Send stays dim and does nothing while the box is empty. */
@Composable
private fun Reply(draft: String, onDraft: (String) -> Unit, appName: String, problem: String?, onSend: () -> Unit) {
    Column {
        GemTextBox(draft, onDraft, prompt = "reply in $appName")
        if (problem != null) Note(problem)
        Spacer(Modifier.height(gemUnits(8f)))
        GemWideButton(GemIcon.Send, "send", enabled = draft.isNotBlank(), onClick = onSend)
    }
}

/** Words typed but not sent, read-only and selectable so they can be copied into the app. */
@Composable
private fun UnsentDraft(draft: String, appName: String) {
    Column {
        Note("not sent. your words, to copy into $appName:")
        SelectionContainer(Modifier.padding(horizontal = gemUnits(8f))) {
            BasicText(draft, style = GemType.Message.copy(color = LocalPalette.current.text).onCanvas())
        }
    }
}

@Composable
private fun Note(text: String) {
    GemText(
        text,
        GemType.Detail,
        Modifier.padding(horizontal = gemUnits(8f)).hangFrom(8f, GemType.Detail).padding(bottom = gemUnits(8f)),
        color = LocalPalette.current.dim,
        maxLines = 4,
    )
}
