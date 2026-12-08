package io.github.xerootg.gemstone.contacts

import io.github.xerootg.gemstone.ui.AllLines
import io.github.xerootg.gemstone.ui.scrubberWidth
import io.github.xerootg.gemstone.ui.scrollBar
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.LifecycleResumeEffect
import android.content.pm.ShortcutInfo
import io.github.xerootg.gemstone.data.AppEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.xerootg.gemstone.GemApp
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.ui.Alignment
import io.github.xerootg.gemstone.ui.AlphabetScrubber
import io.github.xerootg.gemstone.ui.groupLetter
import io.github.xerootg.gemstone.data.Contact
import io.github.xerootg.gemstone.data.ContactMethods
import io.github.xerootg.gemstone.data.Pin
import io.github.xerootg.gemstone.motion.gemItem
import io.github.xerootg.gemstone.ui.LetterMarker
import io.github.xerootg.gemstone.ui.MarkerShape
import io.github.xerootg.gemstone.ui.LocalOverlay
import io.github.xerootg.gemstone.ui.LocalPalette
import io.github.xerootg.gemstone.ui.MenuAction
import io.github.xerootg.gemstone.ui.OverlayState
import io.github.xerootg.gemstone.ui.GemPivot
import io.github.xerootg.gemstone.ui.GemRow
import io.github.xerootg.gemstone.ui.GemScreen
import io.github.xerootg.gemstone.ui.GemText
import io.github.xerootg.gemstone.ui.GemType
import io.github.xerootg.gemstone.ui.gemUnits

private fun pinOf(contact: Contact) = Pin.Contact(contact.lookup, contact.id, contact.name)

private fun contactActions(app: GemApp, overlay: OverlayState, contact: Contact) {
    val pin = pinOf(contact)
    overlay.show(
        contact.name,
        listOf(
            MenuAction(if (app.prefs.isPinned(pin)) "unpin from home" else "pin to home") { app.prefs.togglePin(pin) },
            MenuAction("open contact card") { app.contacts.openCard(contact) },
        ),
    )
}

@Composable
fun ContactsScreen(app: GemApp, requestAccess: () -> Unit, onOpen: (Contact) -> Unit) {
    val granted by app.contacts.granted.collectAsState()
    val contacts by app.contacts.contacts.collectAsState()
    val palette = LocalPalette.current
    GemScreen("contacts", contentTop = 65f) {
        if (!granted) {
            GemRow(
                title = "allow contacts access",
                detail = "needed to list your contacts here",
                detailLines = AllLines,
                modifier = Modifier.gemItem(0),
                onClick = requestAccess,
            )
            return@GemScreen
        }
        val favourites = remember(contacts) { contacts.filter { it.starred } }
        GemPivot(listOf("all", "favorites")) { page ->
            val shown = if (page == 0) contacts else favourites
            if (shown.isEmpty()) {
                GemText(
                    if (page == 0) "no contacts on this phone" else "star a contact to see it here",
                    GemType.Detail,
                    Modifier.padding(horizontal = gemUnits(8f), vertical = 12.dp),
                    color = palette.dim,
                )
            } else {
                ContactList(app, shown, grouped = page == 0, onOpen = onOpen)
            }
        }
    }
}

@Composable
private fun ContactList(app: GemApp, contacts: List<Contact>, grouped: Boolean, onOpen: (Contact) -> Unit) {
    val overlay = LocalOverlay.current
    val listState = rememberLazyListState()
    // A null entry is a letter header for the contact that follows it.
    val rows = remember(contacts, grouped) {
        buildList<Pair<String?, Contact>> {
            var letter = ""
            for (contact in contacts) {
                val next = groupLetter(contact.name)
                if (grouped && next != letter) {
                    letter = next
                    add(next to contact)
                }
                add(null to contact)
            }
        }
    }
    val present = remember(rows) { rows.mapNotNull { it.first }.toSet() }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().padding(end = if (grouped) scrubberWidth() else 0.dp).then(if (grouped) Modifier else Modifier.scrollBar(listState)),
            contentPadding = WindowInsets.navigationBars.asPaddingValues(),
        ) {
            itemsIndexed(rows, key = { _, row -> (row.first ?: "c") + row.second.id }) { index, (header, contact) ->
                val slot = Modifier.gemItem { index - listState.firstVisibleItemIndex + 1 }
                if (header != null) {
                    LetterMarker(header, MarkerShape.Row, slot)
                } else {
                    GemRow(
                        title = contact.name,
                        modifier = slot,
                        onLongClick = { contactActions(app, overlay, contact) },
                        quick = true,
                        onClick = { onOpen(contact) },
                    )
                }
            }
        }
        if (grouped && present.isNotEmpty()) {
            AlphabetScrubber(present, Modifier.align(Alignment.CenterEnd).navigationBarsPadding()) { letter ->
                val target = rows.indexOfFirst { it.first == letter }
                if (target >= 0) listState.requestScrollToItem(target)
            }
        }
    }
}

/**
 * A contact's page: call, text and email rows, then the ways apps reach them (a chat or a call
 * an app added to the contact, and the conversations apps offer with them), then pinning and
 * the contact card. The apps' ways are read again on each return, as an app may have changed them meanwhile.
 */
@Composable
fun ContactDetailScreen(app: GemApp, contact: Contact) {
    val methods by produceState<ContactMethods?>(null, contact.id) { value = app.contacts.methods(contact.id) }
    var resumes by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        resumes++
        onPauseOrDispose { }
    }
    val changed by app.shortcuts.changed.collectAsState()
    val apps by app.apps.apps.collectAsState()
    // Null until first read, so the page comes in whole; a later read keeps the old rows meanwhile.
    val appMethods by produceState<List<AppMethod>?>(null, contact.id, resumes) { value = app.contactApps.of(contact.id) }
    val talks by produceState<List<Pair<AppEntry, ShortcutInfo>>?>(null, contact.id, changed, resumes, apps) {
        value = withContext(Dispatchers.IO) {
            app.shortcuts.conversationsWith(contact.lookup, contact.id).mapNotNull { info -> entryOf(apps, info.`package`)?.let { it to info } }
        }
    }
    val pin = pinOf(contact)
    GemScreen(contact.name.lowercase()) {
        val list = rememberLazyListState()
        LazyColumn(Modifier.fillMaxSize().scrollBar(list), list, contentPadding = WindowInsets.navigationBars.asPaddingValues()) {
            val loaded = methods ?: return@LazyColumn
            val viaApps = appMethods ?: return@LazyColumn
            val conversations = talks ?: return@LazyColumn
            var slot = 0
            for ((label, number) in loaded.phones) {
                val callSlot = slot++
                val textSlot = slot++
                item {
                    GemRow("call $label", Modifier.gemItem(callSlot), detail = number) { app.contacts.dial(number) }
                }
                item {
                    GemRow("text $label", Modifier.gemItem(textSlot), detail = number) { app.contacts.text(number) }
                }
            }
            for ((label, address) in loaded.emails) {
                val emailSlot = slot++
                item {
                    GemRow("email $label", Modifier.gemItem(emailSlot), detail = address) { app.contacts.email(address) }
                }
            }
            for (method in viaApps) {
                val methodSlot = slot++
                item(key = "m${method.dataId}") { MethodRow(app, contact, method, viaApps, Modifier.gemItem(methodSlot)) }
            }
            for ((entry, info) in conversations) {
                val talkSlot = slot++
                item(key = "s${entry.key}|${info.id}") { ConversationRow(app, entry, info, Modifier.gemItem(talkSlot)) }
            }
            val tail = slot
            item {
                GemRow(
                    if (app.prefs.isPinned(pin)) "unpin from home" else "pin to home",
                    Modifier.gemItem(tail),
                ) { app.prefs.togglePin(pin) }
            }
            item {
                GemRow("open contact card", Modifier.gemItem(tail + 1)) { app.contacts.openCard(contact) }
            }
        }
    }
}
