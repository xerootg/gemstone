package io.github.xerootg.zunelauncher.contacts

import io.github.xerootg.zunelauncher.ui.AllLines
import io.github.xerootg.zunelauncher.ui.scrubberWidth
import io.github.xerootg.zunelauncher.ui.scrollBar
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
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.xerootg.zunelauncher.ZuneApp
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.ui.Alignment
import io.github.xerootg.zunelauncher.ui.AlphabetScrubber
import io.github.xerootg.zunelauncher.ui.groupLetter
import io.github.xerootg.zunelauncher.data.Contact
import io.github.xerootg.zunelauncher.data.ContactMethods
import io.github.xerootg.zunelauncher.data.Pin
import io.github.xerootg.zunelauncher.motion.zuneItem
import io.github.xerootg.zunelauncher.ui.LetterMarker
import io.github.xerootg.zunelauncher.ui.MarkerShape
import io.github.xerootg.zunelauncher.ui.LocalOverlay
import io.github.xerootg.zunelauncher.ui.LocalPalette
import io.github.xerootg.zunelauncher.ui.MenuAction
import io.github.xerootg.zunelauncher.ui.OverlayState
import io.github.xerootg.zunelauncher.ui.ZunePivot
import io.github.xerootg.zunelauncher.ui.ZuneRow
import io.github.xerootg.zunelauncher.ui.ZuneScreen
import io.github.xerootg.zunelauncher.ui.ZuneText
import io.github.xerootg.zunelauncher.ui.ZuneType
import io.github.xerootg.zunelauncher.ui.zuneUnits

private fun pinOf(contact: Contact) = Pin.Contact(contact.lookup, contact.id, contact.name)

private fun contactActions(app: ZuneApp, overlay: OverlayState, contact: Contact) {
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
fun ContactsScreen(app: ZuneApp, requestAccess: () -> Unit, onOpen: (Contact) -> Unit) {
    val granted by app.contacts.granted.collectAsState()
    val contacts by app.contacts.contacts.collectAsState()
    val palette = LocalPalette.current
    ZuneScreen("contacts", contentTop = 65f) {
        if (!granted) {
            ZuneRow(
                title = "allow contacts access",
                detail = "needed to list your contacts here",
                detailLines = AllLines,
                modifier = Modifier.zuneItem(0),
                onClick = requestAccess,
            )
            return@ZuneScreen
        }
        val favourites = remember(contacts) { contacts.filter { it.starred } }
        ZunePivot(listOf("all", "favorites")) { page ->
            val shown = if (page == 0) contacts else favourites
            if (shown.isEmpty()) {
                ZuneText(
                    if (page == 0) "no contacts on this phone" else "star a contact to see it here",
                    ZuneType.Detail,
                    Modifier.padding(horizontal = zuneUnits(8f), vertical = 12.dp),
                    color = palette.dim,
                )
            } else {
                ContactList(app, shown, grouped = page == 0, onOpen = onOpen)
            }
        }
    }
}

@Composable
private fun ContactList(app: ZuneApp, contacts: List<Contact>, grouped: Boolean, onOpen: (Contact) -> Unit) {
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
                val slot = Modifier.zuneItem { index - listState.firstVisibleItemIndex + 1 }
                if (header != null) {
                    LetterMarker(header, MarkerShape.Row, slot)
                } else {
                    ZuneRow(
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

@Composable
fun ContactDetailScreen(app: ZuneApp, contact: Contact) {
    val methods by produceState<ContactMethods?>(null, contact.id) { value = app.contacts.methods(contact.id) }
    val pin = pinOf(contact)
    ZuneScreen(contact.name.lowercase()) {
        val list = rememberLazyListState()
        LazyColumn(Modifier.fillMaxSize().scrollBar(list), list, contentPadding = WindowInsets.navigationBars.asPaddingValues()) {
            val loaded = methods ?: return@LazyColumn
            var slot = 0
            for ((label, number) in loaded.phones) {
                val callSlot = slot++
                val textSlot = slot++
                item {
                    ZuneRow("call $label", Modifier.zuneItem(callSlot), detail = number) { app.contacts.dial(number) }
                }
                item {
                    ZuneRow("text $label", Modifier.zuneItem(textSlot), detail = number) { app.contacts.text(number) }
                }
            }
            for ((label, address) in loaded.emails) {
                val emailSlot = slot++
                item {
                    ZuneRow("email $label", Modifier.zuneItem(emailSlot), detail = address) { app.contacts.email(address) }
                }
            }
            val tail = slot
            item {
                ZuneRow(
                    if (app.prefs.isPinned(pin)) "unpin from home" else "pin to home",
                    Modifier.zuneItem(tail),
                ) { app.prefs.togglePin(pin) }
            }
            item {
                ZuneRow("open contact card", Modifier.zuneItem(tail + 1)) { app.contacts.openCard(contact) }
            }
        }
    }
}
