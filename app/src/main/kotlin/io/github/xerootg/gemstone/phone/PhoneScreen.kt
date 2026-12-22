package io.github.xerootg.gemstone.phone

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.pm.PackageManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.compose.ui.unit.sp
import io.github.xerootg.gemstone.ui.AllLines
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.padding
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.automation.UnreadableList
import io.github.xerootg.gemstone.calendar.rememberNow
import io.github.xerootg.gemstone.settings.readOnResume
import io.github.xerootg.gemstone.motion.gemPress
import io.github.xerootg.gemstone.ui.GemIcon
import io.github.xerootg.gemstone.ui.GemList
import io.github.xerootg.gemstone.ui.GemPivot
import io.github.xerootg.gemstone.ui.GemRow
import io.github.xerootg.gemstone.ui.GemScreen
import io.github.xerootg.gemstone.ui.GemText
import io.github.xerootg.gemstone.ui.GemToolbar
import io.github.xerootg.gemstone.ui.GemType
import io.github.xerootg.gemstone.ui.LocalOverlay
import io.github.xerootg.gemstone.ui.LocalPalette
import io.github.xerootg.gemstone.ui.MenuAction
import io.github.xerootg.gemstone.ui.PivotState
import io.github.xerootg.gemstone.ui.Question
import io.github.xerootg.gemstone.ui.Status
import io.github.xerootg.gemstone.ui.StripTop
import io.github.xerootg.gemstone.ui.ToolbarAction
import io.github.xerootg.gemstone.ui.gemUnits
import androidx.compose.ui.unit.sp
import java.time.ZonedDateTime

/** The twist's names, in [PhoneSection]'s order. */
internal val Tabs = listOf("history", "speed dial", "keypad")

/** Said while the saved speed dial cannot be read. */
private const val CannotRead = "the saved speed dial cannot be read by this launcher"

/**
 * The phone: a twist of "history", every call Android logged with the last one named under the
 * strip, "speed dial", the nine that are one tap away, and "keypad", where a number is typed and
 * called. What stands in the phone's way (Android not making this launcher the phone, the call
 * log or the texts kept from it) is a row at the top, and goes once it is seen to on a system
 * screen.
 */
@Composable
internal fun PhoneScreen(app: GemApp, pivot: PivotState, open: (PhonePage) -> Unit) {
    val phone = app.phone
    val tick = rememberNow()
    val now = remember(tick) { java.time.Instant.ofEpochMilli(tick).atZone(java.time.ZoneId.systemDefault()) }
    val section = PhoneSection.entries[pivot.section.coerceIn(0, Tabs.lastIndex)]
    val history by phone.history.entries.collectAsState()
    val speedDial by phone.speedDial.collectAsState()
    GemScreen("phone", contentTop = StripTop) {
        GemPivot(
            Tabs,
            caption = caption(section, history, now),
            pivot = pivot,
        ) { page ->
            when (PhoneSection.entries[page]) {
                PhoneSection.History -> HistorySection(app, history, now)
                PhoneSection.SpeedDial -> SpeedDialSection(app, speedDial, open)
                PhoneSection.Keypad -> KeypadSection(app)
            }
        }
    }
}

/** The line under the strip: the last call on the history, and how the other two sections are used. */
private fun caption(section: PhoneSection, history: List<CallEntry>, now: ZonedDateTime): String? = when (section) {
    PhoneSection.History -> history.firstOrNull()?.let {
        "last: ${PhoneLines.title(it)}, ${CallKinds.word(it.kind)}"
    } ?: "no calls yet"
    PhoneSection.SpeedDial -> "hold a row to take it off"
    PhoneSection.Keypad -> "hold 1 for the voicemail"
}

/**
 * The history: every call Android logged, newest first, a tap calling the number back. What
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
            GemToolbar(listOf(ToolbarAction(GemIcon.Open, "contacts") { context.contacts() }))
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
        if (history.isNotEmpty()) {
            item(key = "missed only") {
                GemRow("missed calls only", checked = missedOnly, clickLabel = if (missedOnly) "show every call" else "show missed calls only") {
                    missedOnly = !missedOnly
                }
            }
        }
        val shown = if (missedOnly) history.filter { PhoneLines.missed(it) } else history
        if (shown.isEmpty()) {
            item(key = "empty") { Status(if (history.isEmpty()) "no calls yet" else "no missed calls") }
        }
        items(shown, key = { it.id }) { entry ->
            val number = entry.number
            val title = PhoneLines.title(entry)
            GemRow(
                title = title,
                detail = PhoneLines.detail(entry, now, false, java.util.Locale.getDefault()),
                leading = if (PhoneLines.missed(entry)) {
                    { Box(Modifier.size(gemUnits(7f)).background(LocalPalette.current.accent, CircleShape)) }
                } else {
                    null
                },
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
            ) { if (number.isNotBlank()) phone.call(number) }
        }
    }
}

/** Speed dial: the nine, each one tap away, and the row that fills the next empty slot. */
@Composable
private fun SpeedDialSection(app: GemApp, slots: List<SpeedSlot>, open: (PhonePage) -> Unit) {
    val phone = app.phone
    val overlay = LocalOverlay.current
    val unreadable by phone.slots.unreadable.collectAsState()
    GemList {
        item(key = "toolbar") {
            GemToolbar(listOf(ToolbarAction(GemIcon.Add, "add to speed dial", enabled = slots.size < SpeedDialRules.MOST && !unreadable) { open(PhonePage.Pick) }))
        }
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
            GemRow(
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
    }
}

/**
 * The keypad: the number typed in large figures, who it belongs to under it, the keys of the
 * calculator with the letters beside them, hold 1 for the voicemail, and call as the one
 * accent-filled key.
 */
@Composable
private fun KeypadSection(app: GemApp) {
    val phone = app.phone
    val context = LocalContext.current
    val activity = LocalActivity.current
    val overlay = LocalOverlay.current
    var typed by rememberSaveable { mutableStateOf("") }
    readOnResume { phone.refreshDirectory(); phone.refreshTexts(); true }
    val directory by phone.directory.collectAsState()
    val match = remember(typed, directory) { KeypadRules.match(typed, directory) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val permission = Manifest.permission.SEND_SMS
        app.prefs.noteAnswer(permission, granted, activity?.shouldShowRequestPermissionRationale(permission) == true)
    }

    fun place() {
        // The fallback lives in the phone itself, so a refused call still reaches the dialer.
        val what = typed
        if (KeypadRules.digits(what).isNotEmpty()) phone.call(what)
    }

    GemList {
        item(key = "toolbar") {
            GemToolbar(
                listOf(
                    ToolbarAction(GemIcon.Phone, "call", enabled = KeypadRules.digits(typed).isNotEmpty()) { place() },
                    ToolbarAction(GemIcon.PersonAdd, "save the number", enabled = KeypadRules.digits(typed).isNotEmpty()) { phone.saveContact(typed) },
                ),
            )
        }
        item(key = "typed") {
            val size = when (KeypadRules.digits(typed).length) {
                in 0..12 -> 44f
                in 13..16 -> 32f
                else -> 24f
            }
            GemText(
                typed,
                GemType.Big.copy(fontSize = size.sp, fontWeight = FontWeight.Light),
                Modifier.padding(start = gemUnits(8f)),
            )
            match?.let {
                GemText(
                    "${it.name} \u00b7 ${it.label}",
                    GemType.MenuLine.copy(color = LocalPalette.current.dim),
                    Modifier.padding(start = gemUnits(8f), top = gemUnits(6f)),
                )
            }
        }
        item(key = "keys") { Keys(typed) { typed = it } }
        item(key = "call") {
            val ready = KeypadRules.digits(typed).isNotEmpty()
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = gemUnits(8f))
                    .height(gemUnits(26f))
                    .background(LocalPalette.current.accent)
                    .gemPress(enabled = ready, role = Role.Button) { place() },
                contentAlignment = Alignment.Center,
            ) {
                GemText("call", GemType.MenuLine.copy(color = LocalPalette.current.background, fontWeight = FontWeight.SemiBold))
            }
            Spacer(Modifier.height(gemUnits(12f)))
        }
    }
}

/** The twelve keys: a digit in large light figures, the letters of a phone dial dim beside it. */
@Composable
private fun Keys(typed: String, onType: (String) -> Unit) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val phone = (context.applicationContext as GemApp).phone
    Column(Modifier.fillMaxWidth().padding(horizontal = gemUnits(8f))) {
        listOf(
            listOf("1" to "", "2" to "ABC", "3" to "DEF"),
            listOf("4" to "GHI", "5" to "JKL", "6" to "MNO"),
            listOf("7" to "PQRS", "8" to "TUV", "9" to "WXYZ"),
            listOf("*" to "", "0" to "+", "#" to ""),
        ).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                row.forEach { (digit, letters) ->
                    Box(
                        Modifier
                            .weight(1f)
                            .height(gemUnits(30f))
                            .gemPress(
                                highlight = palette.text,
                                role = Role.Button,
                                onLongClickLabel = if (digit == "1") "call the voicemail" else null,
                                onLongClick = if (digit == "1") {
                                    { phone.voicemail()?.let { what -> phone.call(what) } }
                                } else {
                                    null
                                },
                            ) {
                                onType(typed + digit)
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            GemText(digit, GemType.Big.copy(fontWeight = FontWeight.Light))
                            if (letters.isNotBlank()) {
                                Spacer(Modifier.size(gemUnits(3f)))
                                GemText(letters, GemType.MenuLine.copy(color = palette.dim))
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Opens this app's page in the system settings, where a refused permission can be given back. */
private fun Context.openSettings() = startActivity(
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
)

/** Opens the phone's own contacts, where the whole of them lives. */
private fun Context.contacts() = startActivity(
    Intent(Intent.ACTION_VIEW, ContactsContract.Contacts.CONTENT_URI).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
)

private fun Context.text(number: String) = startActivity(
    Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
)
