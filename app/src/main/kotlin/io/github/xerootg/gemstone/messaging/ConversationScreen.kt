package io.github.xerootg.gemstone.messaging

import androidx.compose.foundation.lazy.itemsIndexed
import io.github.xerootg.gemstone.ui.Dimmed
import io.github.xerootg.gemstone.ui.Quieter
import io.github.xerootg.gemstone.ui.GemToolbar
import io.github.xerootg.gemstone.ui.IdentityPage
import io.github.xerootg.gemstone.ui.IdentityPicture
import io.github.xerootg.gemstone.ui.ToolbarAction
import io.github.xerootg.gemstone.ui.formField
import io.github.xerootg.gemstone.ui.hangFrom
import androidx.compose.foundation.lazy.rememberLazyListState
import android.text.format.DateUtils
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import io.github.xerootg.gemstone.data.Message
import io.github.xerootg.gemstone.data.NotificationService
import io.github.xerootg.gemstone.data.ReplyResult
import io.github.xerootg.gemstone.ui.Hairline
import io.github.xerootg.gemstone.ui.LocalPalette
import io.github.xerootg.gemstone.ui.GemIcon
import io.github.xerootg.gemstone.ui.GemText
import io.github.xerootg.gemstone.ui.GemTextBox
import io.github.xerootg.gemstone.ui.GemType
import io.github.xerootg.gemstone.ui.GemWideButton
import io.github.xerootg.gemstone.ui.gemUnits
import io.github.xerootg.gemstone.ui.onCanvas
import io.github.xerootg.gemstone.ui.Status
import io.github.xerootg.gemstone.ui.Explain

/**
 * One conversation: who it is with and in which app, then its toolbar (open it in the app, mark
 * as read), then the messages its notification carries, oldest first, and under the line after
 * them a box to reply in when the app put a reply action on the notification. When the
 * notification goes away, or comes back for someone else, the page says it has gone, keeps what
 * it last showed, dimmed, and the toolbar still opens the app.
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
    // Every item is keyed, so a message arriving above the reply box moves the box instead of
    // rebuilding it, which would close the keyboard in the middle of typing.
    val list = rememberLazyListState()
    // Read once for the whole list: the minute, so midnight turns today's times into dates, and
    // the zone and 12/24-hour choice, so changing either in the system's settings shows at once.
    val now = rememberNow()
    val clock = rememberTimeSetting(now)
    val group = shown?.group == true

    // A form: the list keeps its foot above the keyboard, and the navigation bar's room is left
    // out while the keyboard covers it; see [GemList].
    IdentityPage(
        header = titleOf(screen.who, entry).lowercase(),
        form = true,
        name = titleOf(shown?.title ?: screen.who, entry),
        detail = if (group) "$name · group" else name,
        listState = list,
        picture = { AppPicture(app, entry, gemUnits(IdentityPicture)) },
    ) {
        item(key = "toolbar") {
            val readKey = live?.markReadKey
            GemToolbar(
                listOf(
                    // The notification's own way in while it is up, else the app itself.
                    openButton(live != null, entry != null, appsKnown = inbox.apps.isNotEmpty()).let { open ->
                        ToolbarAction(GemIcon.Open, "open in $name", enabled = open.enabled, why = open.why) { openIn(app, live, entry) }
                    },
                    ToolbarAction(
                        GemIcon.Done,
                        "mark as read",
                        enabled = readKey != null,
                        // Once the notification has gone, the line under the toolbar says so.
                        why = if (live != null) "mark as read only when $name offers it on its notification" else null,
                    ) {
                        readProblem = when (readKey?.let { NotificationService.markRead(it, screen.id, screen.who) }) {
                            ReplyResult.Gone -> "not marked as read: the notification has gone. open $name to read it there"
                            ReplyResult.Failed -> "not marked as read: $name did not take it. open it to read it there"
                            else -> null
                        }
                    },
                ),
                gap = MessagesGap,
            )
        }
        readProblem?.let { line -> item(key = "readProblem") { Explain(line, Modifier.padding(bottom = gemUnits(MessagesGap))) } }
        if (live == null) {
            item(key = "gone") {
                Status("the notification has gone: nothing newer shows here and replies have stopped", Modifier.padding(bottom = gemUnits(MessagesGap)))
            }
        }
        val conversation = shown ?: return@IdentityPage
        val keys = messageKeys(conversation.messages)
        itemsIndexed(conversation.messages, key = { index, _ -> keys[index] }, contentType = { _, _ -> "message" }) { index, message ->
            MessageBlock(message, conversation.group, now, clock, faded = live == null, gapBelow = index < conversation.messages.lastIndex)
        }
        item(key = "line") { Hairline(Modifier.padding(vertical = gemUnits(10f))) }
        if (live == null) {
            // The box went with the notification; what was typed stays readable and can be
            // copied into the app, but there is nothing to send it with here.
            if (draft.isNotBlank()) item(key = "draft") { UnsentDraft(draft, name) }
            return@IdentityPage
        }
        item(key = "reply") {
            val key = live.replyKey
            if (key == null) {
                Explain("$name does not offer replies on its notification; open it to reply", form = true)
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
    }
}

/** The gap between the toolbar, or a line under it, and the first message, in units. */
private const val MessagesGap = 24f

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
                GemText("$it  ", GemType.Note, Modifier.hangFrom(0f, GemType.Note), color = palette.text.copy(alpha = Dimmed))
            }
            GemText(time, GemType.Line, Modifier.hangFrom(0f, GemType.Line), color = palette.text.copy(alpha = Quieter))
        }
        BasicText(message.text, style = GemType.Message.copy(color = palette.text).onCanvas())
    }
}

/** The height of a message's line of who and when, in units. */
private const val DateSlot = 18f

/** The reply box and the send control under it. Send stays dim and does nothing while the box is empty. */
@Composable
private fun Reply(draft: String, onDraft: (String) -> Unit, appName: String, problem: String?, onSend: () -> Unit) {
    // The whole reply is one field of the form: tapping send keeps the keyboard up for the next line.
    Column(Modifier.formField()) {
        GemTextBox(draft, onDraft, prompt = "reply in $appName")
        if (problem != null) Explain(problem, form = true)
        Spacer(Modifier.height(gemUnits(8f)))
        GemWideButton(GemIcon.Send, "send", enabled = draft.isNotBlank(), onClick = onSend)
    }
}

/** Words typed but not sent, read-only and selectable so they can be copied into the app. */
@Composable
private fun UnsentDraft(draft: String, appName: String) {
    Column {
        Explain("not sent. your words, to copy into $appName:", form = true)
        SelectionContainer(Modifier.padding(horizontal = gemUnits(8f))) {
            BasicText(draft, style = GemType.Message.copy(color = LocalPalette.current.text).onCanvas())
        }
    }
}
