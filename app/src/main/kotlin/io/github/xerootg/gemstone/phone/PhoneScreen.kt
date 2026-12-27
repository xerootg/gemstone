package io.github.xerootg.gemstone.phone

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.automation.UnreadableList
import io.github.xerootg.gemstone.calendar.rememberNow
import io.github.xerootg.gemstone.motion.HoldTiming
import io.github.xerootg.gemstone.motion.gemHold
import io.github.xerootg.gemstone.motion.gemPress
import io.github.xerootg.gemstone.motion.rememberHold
import io.github.xerootg.gemstone.settings.readOnResume
import io.github.xerootg.gemstone.ui.AllLines
import io.github.xerootg.gemstone.ui.EntryKind
import io.github.xerootg.gemstone.ui.GemIcon
import io.github.xerootg.gemstone.ui.GemList
import io.github.xerootg.gemstone.ui.GemPivot
import io.github.xerootg.gemstone.ui.GemRow
import io.github.xerootg.gemstone.ui.GemScreen
import io.github.xerootg.gemstone.ui.GemText
import io.github.xerootg.gemstone.ui.GemTextBox
import io.github.xerootg.gemstone.ui.GemToolbar
import io.github.xerootg.gemstone.ui.GemType
import io.github.xerootg.gemstone.ui.JumpMarker
import io.github.xerootg.gemstone.ui.LetterIndex
import io.github.xerootg.gemstone.ui.LetterRow
import io.github.xerootg.gemstone.ui.LocalOverlay
import io.github.xerootg.gemstone.ui.MarkerShape
import io.github.xerootg.gemstone.ui.onAccent
import io.github.xerootg.gemstone.ui.LocalPalette
import io.github.xerootg.gemstone.ui.listFoot
import io.github.xerootg.gemstone.ui.lettered
import io.github.xerootg.gemstone.ui.MenuAction
import io.github.xerootg.gemstone.ui.PivotState
import io.github.xerootg.gemstone.ui.Question
import io.github.xerootg.gemstone.ui.rememberLetterJump
import io.github.xerootg.gemstone.ui.RoundButton
import io.github.xerootg.gemstone.ui.RoundSpec
import io.github.xerootg.gemstone.ui.RowText
import io.github.xerootg.gemstone.ui.Status
import io.github.xerootg.gemstone.ui.StripTop
import io.github.xerootg.gemstone.ui.ToolbarAction
import io.github.xerootg.gemstone.ui.brightenWith
import io.github.xerootg.gemstone.ui.gemUnits
import io.github.xerootg.gemstone.ui.hangFrom
import java.time.ZonedDateTime

/** The twist's names, in [PhoneSection]'s order. */
internal val Tabs = listOf("history", "speed dial", "keypad", "contacts")

/** Said while the saved speed dial cannot be read. */
private const val CannotRead = "the saved speed dial cannot be read by this launcher"

// The keypad's measures, from the approved mockup. The mockup drew them in pixels on a
// 1080-wide screen, where one canvas unit is about 4 px; these are its numbers in units.
private const val KeyAcross = 69f
private const val KeyPitch = 76f
private const val CallWide = 161f
private const val CallTall = 38f

/** The round call button at a row's right: a 26-unit ring in a cell as tall as the row. */
private val RowCallButton = RoundSpec(40f, 64f, 30f, 26f, 40f)

/** The round button that saves a typed number, and the one that adds to speed dial. */
private val SaveButton = RoundSpec(48f, 48f, 42f, 37f, 52f)
private val AddButton = RoundSpec(52f, 52f, 44f, 38f, 56f)

/**
 * The phone: a twist of "history", every call Android logged, "speed dial", the nine that are
 * one tap away, "keypad", where a number is typed, who it belongs to is named under it, and the
 * call goes out as the screen's one accent, and "contacts", every contact the launcher may read,
 * alphabetical under their letters, with a search over them and a tap opening their numbers.
 * What stands in the phone's way (Android not making this launcher the phone, the call log or
 * the texts kept from it) is a row at the top, and goes once it is seen to on a system screen.
 */
@Composable
internal fun PhoneScreen(app: GemApp, pivot: PivotState, open: (PhonePage) -> Unit) {
    val phone = app.phone
    val tick = rememberNow()
    val now = remember(tick) { java.time.Instant.ofEpochMilli(tick).atZone(java.time.ZoneId.systemDefault()) }
    val history by phone.history.entries.collectAsState()
    val speedDial by phone.speedDial.collectAsState()
    GemScreen("phone", contentTop = StripTop) {
        GemPivot(Tabs, pivot = pivot) { page ->
            when (PhoneSection.entries[page]) {
                PhoneSection.History -> HistorySection(app, history, now)
                PhoneSection.SpeedDial -> SpeedDialSection(app, speedDial, open)
                PhoneSection.Keypad -> KeypadSection(app)
                PhoneSection.Contacts -> ContactsSection(app, open)
            }
        }
    }
}

/**
 * The history: every call Android logged, newest first, a tap calling the number back and a
 * missed call named in the accent. The missed-only filter is the section's toolbar button. What
 * stands in the phone's way comes first, as a row each: Android not making this launcher the
 * phone, the call log kept from it, texts kept from it.
 */
@Composable
private fun HistorySection(app: GemApp, history: List<CallEntry>, now: ZonedDateTime) {
    val phone = app.phone
    val context = LocalContext.current
    val overlay = LocalOverlay.current
    val granted by phone.history.granted.collectAsState()
    val texts by phone.textsAllowed.collectAsState()
    val activity = LocalActivity.current
    var missedOnly by rememberSaveable { mutableStateOf(false) }
    var askedPermission by remember { mutableStateOf<String?>(null) }

    // Each of these is changed on a system screen, or by Android itself when the role is granted:
    // read again each time the history comes back.
    readOnResume { phone.history.refresh(); true }
    readOnResume { phone.refreshTexts(); true }
    val dialer = readOnResume { PhoneRoles.isDialer(context) }
    val askRole = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        // Each answer is kept, so a refusal for good opens the settings page instead of a question that says nothing.
        val permission = askedPermission ?: return@rememberLauncherForActivityResult
        app.prefs.noteAnswer(permission, granted, activity?.shouldShowRequestPermissionRationale(permission) == true)
    }

    /** Asks for [permission] where a question can still be answered, else this app's settings page. */
    fun askOrSettings(permission: String) {
        askedPermission = permission
        val canAsk = ContextCompat.checkSelfPermission(context, permission) != PackageManager.PERMISSION_GRANTED &&
            (!app.prefs.hasRefused(permission) || activity?.shouldShowRequestPermissionRationale(permission) == true)
        if (canAsk) ask.launch(permission) else context.openSettings()
    }
    val roleIntent = remember { PhoneRoles.requestIntent(context) }

    GemList {
        item(key = "toolbar") {
            // The missed-only filter is the section's one toolbar button, and says which way it turns.
            GemToolbar(
                if (history.isNotEmpty()) {
                    listOf(
                        ToolbarAction(GemIcon.Flag, if (missedOnly) "show every call" else "show missed calls only") {
                            missedOnly = !missedOnly
                        },
                    )
                } else {
                    emptyList()
                },
            )
        }
        if (!dialer) {
            item(key = "role") {
                GemRow(
                    "answer calls here",
                    detail = "make this launcher the phone, so its history, its keys and its screens are the ones calls come to",
                    enabled = roleIntent != null || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q,
                    detailLines = AllLines,
                ) {
                    // Before Android 10 the role has no question of its own: the phone's
                    // default-apps screen is where the dialer is chosen.
                    val intent = roleIntent ?: Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)
                    askRole.launch(intent)
                }
            }
        }
        if (!granted) {
            item(key = "call log") {
                GemRow("read the call history", detail = "without it the history stays empty", detailLines = AllLines) {
                    askOrSettings(Manifest.permission.READ_CALL_LOG)
                }
            }
        }
        if (!texts) {
            item(key = "texts") {
                GemRow(
                    "answer a call with a text",
                    detail = "a call you cannot take is sent one of three replies instead",
                    detailLines = AllLines,
                ) { askOrSettings(Manifest.permission.SEND_SMS) }
            }
        }
        val shown = if (missedOnly) history.filter { PhoneLines.missed(it) } else history
        if (shown.isEmpty()) {
            item(key = "empty") { Status(if (history.isEmpty()) "no calls yet" else "no missed calls") }
        }
        items(shown, key = { it.id }) { entry ->
            val number = entry.number
            val title = PhoneLines.title(entry)
            CallRow(
                title = title,
                detail = PhoneLines.detail(entry, now, false, java.util.Locale.getDefault()),
                missed = PhoneLines.missed(entry),
                callable = number.isNotBlank(),
                clickLabel = "call back",
                onLongClick = {
                    overlay.show(
                        title,
                        listOfNotNull(
                            number.takeIf { it.isNotBlank() }?.let { what ->
                                MenuAction("text") { context.text(what) }
                            },
                            number.takeIf { it.isNotBlank() }?.let { what ->
                                MenuAction("copy the number") {
                                    val board = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    board?.setPrimaryClip(ClipData.newPlainText("number", what))
                                }
                            },
                        ),
                    )
                },
            ) { phone.call(number) }
        }
    }
}

/** Speed dial: the nine, each one tap away, the hold that takes one off, and the next empty slot. */
@Composable
private fun SpeedDialSection(app: GemApp, slots: List<SpeedSlot>, open: (PhonePage) -> Unit) {
    val phone = app.phone
    val overlay = LocalOverlay.current
    val unreadable by phone.slots.unreadable.collectAsState()
    GemList {
        if (unreadable) {
            item(key = "unreadable") {
                UnreadableList(
                    CannotRead,
                    "add to speed dial",
                    reload = { phone.slots.reload() },
                    startOver = { phone.slots.startOver() },
                    lost = "the slots saved before are lost.",
                )
            }
        }
        if (slots.isEmpty() && !unreadable) {
            item(key = "empty") { Status("no speed dial yet: tap the plus to add one") }
        }
        items(slots.size, key = { slots[it].number }) { i ->
            val slot = slots[i]
            CallRow(
                title = slot.name,
                detail = "${slot.label} \u00b7 ${slot.number}",
                enabled = !unreadable,
                clickLabel = "call",
                onLongClick = {
                    overlay.ask(
                        Question("take ${slot.name} off speed dial?", "take it off", onConfirm = { phone.removeSpeedSlot(slot.number) }),
                    )
                },
            ) { phone.call(slot.number) }
        }
        if (!unreadable) {
            item(key = "hint") {
                GemText(
                    "hold a row to take it off speed dial",
                    GemType.Item.copy(fontWeight = FontWeight.Normal, fontSize = 13.5f.sp, lineHeight = 13.5f.sp, color = LocalPalette.current.dim),
                    Modifier.padding(start = gemUnits(9f), top = gemUnits(10f)),
                )
            }
            item(key = "add") {
                AddRow(enabled = slots.size < SpeedDialRules.MOST) { open(PhonePage.Pick) }
            }
        }
    }
}

/** The row that fills the next empty slot: the round plus and its word, one touch together. */
@Composable
private fun AddRow(enabled: Boolean, add: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = gemUnits(8f))
            .semantics { contentDescription = "add to speed dial" }
            .gemPress(enabled = enabled, role = Role.Button, onClick = add),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RoundButton(GemIcon.Add, AddButton, enabled = enabled, onClick = add)
        GemText(
            "add to speed dial",
            GemType.Item.copy(fontWeight = FontWeight.SemiBold, fontSize = 18f.sp, lineHeight = 18f.sp),
            Modifier.padding(start = gemUnits(6f)),
        )
    }
}

/**
 * A call row, as the mockup draws them: the name in front (a missed one in the accent, the one
 * mark it keeps), its line under it, and the round call button at the right. A tap on the row
 * or the button calls; a hold opens whatever [onLongClick] says. The two lines keep the
 * framework's Item and Detail styles, and the row is held and lit the way [GemRow] holds its own.
 */
@Composable
private fun CallRow(
    title: String,
    detail: String,
    missed: Boolean = false,
    enabled: Boolean = true,
    callable: Boolean = true,
    clickLabel: String?,
    onLongClick: (() -> Unit)? = null,
    call: () -> Unit,
) {
    val palette = LocalPalette.current
    val hold = rememberHold()
    HoldTiming {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = gemUnits(64f))
                .gemHold(hold, onLongClick, call, enabled && callable, onClickLabel = clickLabel)
                .padding(horizontal = gemUnits(8f)),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f).padding(bottom = gemUnits(8f))) {
                RowText(
                    title,
                    GemType.Item,
                    when {
                        !enabled -> palette.faint
                        missed -> palette.accent
                        else -> palette.text
                    },
                    Modifier.hangFrom(8f, GemType.Item),
                    glow = hold::level,
                )
                RowText(
                    detail,
                    GemType.Detail,
                    palette.text,
                    Modifier.padding(start = gemUnits(1f)).hangFrom(33f, GemType.Detail).brightenWith(hold),
                )
            }
            RoundButton(GemIcon.Phone, RowCallButton, enabled = enabled && callable, description = "call", onClick = call)
        }
    }
}

/**
 * The keypad: the number typed in large light figures with the backspace at its right, who it
 * belongs to under it, the keys of the dial with their letters beside them, and call as the one
 * accent-filled button with save next to it. The voicemail keeps its key's hold and a toolbar
 * button of its own.
 */
@Composable
private fun KeypadSection(app: GemApp) {
    val phone = app.phone
    var typed by rememberSaveable { mutableStateOf("") }
    readOnResume { phone.refreshDirectory(); phone.refreshTexts(); true }
    val directory by phone.directory.collectAsState()
    val match = remember(typed, directory) { KeypadRules.match(typed, directory) }

    fun place() {
        // The fallback lives in the phone itself, so a refused call still reaches the dialer.
        val what = typed
        if (KeypadRules.digits(what).isNotEmpty()) phone.call(what)
    }

    GemList {
        item(key = "toolbar") {
            GemToolbar(
                listOf(ToolbarAction(GemIcon.Phone, "call the voicemail") { phone.voicemail()?.let { what -> phone.call(what) } }),
                gap = 4f,
            )
        }
        item(key = "typed") { NumberLine(typed) { typed = typed.dropLast(1) } }
        item(key = "match") { MatchLine(match) { phone.call(it.number) } }
        item(key = "keys") {
            Spacer(Modifier.height(gemUnits(8f)))
            Keys(typed) { typed = it }
        }
        item(key = "call") {
            CallAndSave(KeypadRules.digits(typed).isNotEmpty(), call = { place() }) { phone.saveContact(typed) }
        }
    }
}

/** The typed number in large light figures, with the backspace at its right. */
@Composable
private fun NumberLine(typed: String, onBack: () -> Unit) {
    val palette = LocalPalette.current
    val figure = when (KeypadRules.digits(typed).length) {
        in 0..12 -> 44f
        in 13..16 -> 32f
        else -> 24f
    }
    Row(
        Modifier.fillMaxWidth().padding(start = gemUnits(9f), end = gemUnits(8f)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GemText(
            typed,
            GemType.Big.copy(fontSize = figure.sp, lineHeight = figure.sp, fontWeight = FontWeight.Light),
            Modifier.weight(1f),
        )
        Box(
            Modifier
                .size(gemUnits(30f))
                .semantics { contentDescription = "backspace" }
                .gemPress(enabled = typed.isNotEmpty(), highlight = palette.text, role = Role.Button, onClick = onBack),
            contentAlignment = Alignment.Center,
        ) {
            // The backspace of the mockup: a rounded box with an x, drawn here, for no glyph of
            // the ramp is one.
            val ink = if (typed.isEmpty()) palette.faint else palette.text
            Spacer(
                Modifier
                    .size(gemUnits(22f), gemUnits(13.5f))
                    .drawBehind {
                        val s = size.width / 2f
                        val half = size.height / 2f
                        val line = s * 0.227f
                        drawRoundRect(
                            ink,
                            Offset(center.x - s, center.y - half),
                            Size(2f * s, 2f * half),
                            CornerRadius(s * 0.16f),
                            style = Stroke(line),
                        )
                        val thin = line * 0.9f
                        drawLine(ink, Offset(center.x - 0.4f * s, center.y - 0.26f * s), Offset(center.x + 0.15f * s, center.y + 0.26f * s), thin)
                        drawLine(ink, Offset(center.x + 0.15f * s, center.y - 0.26f * s), Offset(center.x - 0.4f * s, center.y + 0.26f * s), thin)
                    },
            )
        }
    }
}

/** The line under the number: who it belongs to, a tap calling them; empty while no one matches. */
@Composable
private fun MatchLine(match: Match?, call: (Match) -> Unit) {
    val palette = LocalPalette.current
    Box(Modifier.fillMaxWidth().padding(start = gemUnits(9f)).height(gemUnits(12f))) {
        match?.let {
            GemText(
                "${it.name} \u00b7 ${it.label}",
                GemType.Item.copy(fontWeight = FontWeight.Normal, fontSize = 16.5f.sp, lineHeight = 16.5f.sp, color = palette.dim),
                Modifier.gemPress(highlight = palette.text, role = Role.Button, onClickLabel = "call") { call(it) },
            )
        }
    }
}

/** The twelve keys: a digit in large light figures, the letters of the dial dim beside it. */
@Composable
private fun Keys(typed: String, onType: (String) -> Unit) {
    Box {
        Column(Modifier.fillMaxWidth().padding(start = gemUnits(9f))) {
            listOf(
                listOf("1" to "", "2" to "ABC", "3" to "DEF"),
                listOf("4" to "GHI", "5" to "JKL", "6" to "MNO"),
                listOf("7" to "PQRS", "8" to "TUV", "9" to "WXYZ"),
                listOf("*" to "", "0" to "+", "#" to ""),
            ).forEach { row ->
                Row {
                    row.forEach { (digit, letters) ->
                        Key(digit, letters, typed, onType, Modifier.width(gemUnits(KeyAcross)).height(gemUnits(KeyPitch)))
                    }
                }
            }
        }
        // Under the 1 key, where the mockup draws it; the key's own hold says it to a screen reader.
        GemText(
            "hold for voicemail",
            GemType.Item.copy(fontWeight = FontWeight.Normal, fontSize = 11.5f.sp, lineHeight = 11.5f.sp, color = LocalPalette.current.dim),
            Modifier.offset(x = gemUnits(47f), y = gemUnits(32f)).clearAndSetSemantics {},
        )
    }
}

/** One key: the whole cell is the touch, the digit at its upper left and its letters beside it. */
@Composable
private fun Key(digit: String, letters: String, typed: String, onType: (String) -> Unit, modifier: Modifier) {
    val palette = LocalPalette.current
    val phone = (LocalContext.current.applicationContext as GemApp).phone
    Box(
        modifier
            .gemPress(
                highlight = palette.text,
                role = Role.Button,
                onLongClickLabel = when (digit) {
                    "1" -> "call the voicemail"
                    "0" -> "insert +"
                    else -> null
                },
                onLongClick = when (digit) {
                    "1" -> ({ phone.voicemail()?.let { what -> phone.call(what) } })
                    "0" -> ({ onType(typed + "+") })
                    else -> null
                },
            ) {
                onType(typed + digit)
            },
    ) {
        GemText(
            digit,
            GemType.Big.copy(fontWeight = FontWeight.Light, fontSize = 48f.sp, lineHeight = 48f.sp),
            Modifier.offset(x = gemUnits(8.5f), y = gemUnits(2.5f)),
        )
        if (letters.isNotBlank()) {
            GemText(
                letters,
                GemType.Item.copy(fontWeight = FontWeight.Normal, fontSize = 14.5f.sp, lineHeight = 14.5f.sp, color = palette.dim),
                Modifier.offset(x = gemUnits(37f), y = gemUnits(18.5f)),
            )
        }
    }
}

/** Call as the screen's one accent, and the round button that saves the number beside it. */
@Composable
private fun CallAndSave(ready: Boolean, call: () -> Unit, save: () -> Unit) {
    val palette = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().padding(start = gemUnits(9f), end = gemUnits(8f), top = gemUnits(4f)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(gemUnits(CallWide), gemUnits(CallTall))
                .background(palette.accent, RoundedCornerShape(gemUnits(2.5f)))
                .semantics { contentDescription = "call" }
                .gemPress(enabled = ready, role = Role.Button, onClick = call),
            contentAlignment = Alignment.Center,
        ) {
            GemText("call", GemType.Item.copy(fontSize = 24f.sp, lineHeight = 24f.sp, color = palette.onAccent()))
        }
        Spacer(Modifier.width(gemUnits(14f)))
        RoundButton(GemIcon.PersonAdd, SaveButton, enabled = ready, description = "save the number", onClick = save)
        GemText(
            "save",
            GemType.Item.copy(fontWeight = FontWeight.SemiBold, fontSize = 16f.sp, lineHeight = 16f.sp),
            Modifier.padding(start = gemUnits(4f)),
            color = if (ready) palette.text else palette.faint,
        )
    }
}

/**
 * The contacts: every contact the launcher may read, alphabetical under their letter markers with
 * the index down the right edge, and the search box over them — a name or a number carrying what
 * was typed keeps its contact, and an empty box keeps every one. A tap opens the contact's own
 * page. Where the launcher may not read any, the picker's own line and way out stand in their
 * place.
 */
@Composable
private fun ContactsSection(app: GemApp, open: (PhonePage) -> Unit) {
    val phone = app.phone
    val context = LocalContext.current
    readOnResume { phone.refreshDirectory(); true }
    val directory by phone.directory.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    val filtered = remember(directory, query) { ContactsRules.search(directory, query) }
    val list = remember(filtered) { lettered(filtered, DirectoryEntry::name) { "c${it.name} ${it.numbers.joinToString(" ") { (_, n) -> n }}" } }
    val state = rememberLazyListState()
    // The search box is the list's first item, so a letter's row sits one further down.
    val jump = rememberLetterJump(list, null) { state.requestScrollToItem(it + 1) }
    Box(Modifier.fillMaxSize()) {
        GemList(
            state = state,
            form = true,
            index = true,
            empty = if (directory.isNotEmpty() && filtered.isEmpty()) "no contacts match the search" else null,
        ) {
            item(key = "search") {
                GemTextBox(query, { query = it }, "search", kind = EntryKind.Search)
            }
            if (directory.isEmpty()) {
                item(key = "none") {
                    Status("no contacts to read: the launcher needs its contacts allowed to list them here")
                }
                item(key = "contacts app") {
                    GemRow("open the contacts app", detail = "where the whole of them lives") {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, ContactsContract.Contacts.CONTENT_URI)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    }
                }
            } else {
                items(list.rows, key = { it.key }) { row ->
                    when (row) {
                        is LetterRow.Header -> JumpMarker(row.letter, MarkerShape.Row, jump)
                        is LetterRow.Item -> {
                            val contact = row.item
                            GemRow(
                                title = contact.name,
                                detail = contact.numbers.joinToString(" \u00b7 ") { (label, number) -> "$label $number" },
                                clickLabel = "show their numbers",
                            ) { open(PhonePage.Contact(contact)) }
                        }
                    }
                }
            }
        }
        LetterIndex(jump, Modifier.align(Alignment.CenterEnd).padding(bottom = listFoot()))
    }
}

/**
 * A contact's own page: their name, then one row per number in the shape the history and speed
 * dial share — the label in front, the number under it, the round call button at the right. A
 * tap calls; the hold offers the number to speed dial, which the next free slot takes the way
 * the picker writes it.
 */
@Composable
internal fun ContactScreen(app: GemApp, entry: DirectoryEntry) {
    val phone = app.phone
    val overlay = LocalOverlay.current
    val slots by phone.speedDial.collectAsState()
    GemScreen(entry.name) {
        GemList {
            items(entry.numbers.size) { i ->
                val (label, number) = entry.numbers[i]
                CallRow(
                    title = label.ifBlank { "phone" },
                    detail = number,
                    clickLabel = "call",
                    onLongClick = {
                        overlay.show(
                            entry.name,
                            listOf(
                                MenuAction(
                                    "speed dial",
                                    blocked = when {
                                        slots.any { KeypadRules.digits(it.number) == KeypadRules.digits(number) } -> "already on speed dial"
                                        slots.size >= SpeedDialRules.MOST -> "the nine slots are taken"
                                        else -> null
                                    },
                                ) {
                                    phone.addSpeedSlot(SpeedSlot(entry.name, label.ifBlank { "phone" }, number))
                                },
                            ),
                        )
                    },
                ) { phone.call(number) }
            }
        }
    }
}

/** Opens this app's page in the system settings, where a refused permission can be given back. */
private fun Context.openSettings() = startActivity(
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
)

private fun Context.text(number: String) = startActivity(
    Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
)
