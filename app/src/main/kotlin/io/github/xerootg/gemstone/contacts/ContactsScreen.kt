package io.github.xerootg.gemstone.contacts

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.ui.layout.ContentScale
import io.github.xerootg.gemstone.home.InitialTile
import io.github.xerootg.gemstone.ui.GemIcon
import io.github.xerootg.gemstone.ui.GemToolbar
import io.github.xerootg.gemstone.ui.IdentityPage
import io.github.xerootg.gemstone.ui.IdentityPicture
import io.github.xerootg.gemstone.ui.RowPictureLarge
import io.github.xerootg.gemstone.ui.ToolbarAction
import io.github.xerootg.gemstone.ui.gemUnits
import io.github.xerootg.gemstone.ui.GemList
import androidx.compose.foundation.layout.padding
import io.github.xerootg.gemstone.ui.AllLines
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import io.github.xerootg.gemstone.chats.ChatApp
import io.github.xerootg.gemstone.chats.ChatLinkRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import android.content.pm.ShortcutInfo
import io.github.xerootg.gemstone.data.AppEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.produceState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import io.github.xerootg.gemstone.GemApp
import android.content.Context
import androidx.compose.ui.platform.LocalContext
import io.github.xerootg.gemstone.email.MailAccount
import io.github.xerootg.gemstone.email.MailView
import io.github.xerootg.gemstone.email.writeEntries
import io.github.xerootg.gemstone.email.rememberMail
import io.github.xerootg.gemstone.email.writeFrom
import io.github.xerootg.gemstone.ui.rememberReturns
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Alignment
import io.github.xerootg.gemstone.ui.JumpMarker
import io.github.xerootg.gemstone.ui.LetterIndex
import io.github.xerootg.gemstone.ui.listFoot
import io.github.xerootg.gemstone.ui.LetterRow
import io.github.xerootg.gemstone.ui.Lettered
import io.github.xerootg.gemstone.ui.lettered
import io.github.xerootg.gemstone.ui.rememberLetterJump
import io.github.xerootg.gemstone.data.Contact
import io.github.xerootg.gemstone.data.ContactMethods
import io.github.xerootg.gemstone.data.Pin
import io.github.xerootg.gemstone.ui.MarkerShape
import io.github.xerootg.gemstone.ui.LocalOverlay
import io.github.xerootg.gemstone.ui.LocalPalette
import io.github.xerootg.gemstone.ui.MenuAction
import io.github.xerootg.gemstone.ui.OverlayState
import io.github.xerootg.gemstone.ui.GemPivot
import io.github.xerootg.gemstone.ui.GemRow
import io.github.xerootg.gemstone.ui.GemScreen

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
            GemList {
                item {
                    GemRow(
                        title = "allow contacts access",
                        detail = "needed to list your contacts here",
                        detailLines = AllLines,
                        onClick = requestAccess,
                    )
                }
            }
            return@GemScreen
        }
        val favourites = remember(contacts) { contacts.filter { it.starred } }
        val sections = rememberAppSections(app)
        val apps by app.apps.apps.collectAsState()
        GemPivot(listOf("all", "favorites") + sections.map { it.label.lowercase() }) { page ->
            when {
                page == 0 -> ContactList(app, contacts, grouped = true, empty = "no contacts on this phone", onOpen = onOpen)
                page == 1 -> ContactList(app, favourites, grouped = false, empty = "star a contact to see it here", onOpen = onOpen)
                else -> sections.getOrNull(page - 2)?.let { section ->
                    val people = remember(contacts, section) { contacts.filter { it.id in section.contactIds } }
                    ContactList(app, people, grouped = people.isNotEmpty(), empty = "nobody here yet".takeIf { section.links.isEmpty() }, onOpen = onOpen) {
                        if (section.links.isNotEmpty()) {
                            val entry = entryOf(apps, section.pkg)
                            if (entry != null) items(section.links, key = { "l${it.id}" }) { ChatLinkRow(app, it, entry) }
                        }
                    }
                }
            }
        }
    }
}

/**
 * The apps with a page among the contacts (see [appSections]), read again whenever the launcher
 * comes back to the front, as an app may have synced its people meanwhile, and when the contacts,
 * the apps or the saved conversation links change.
 */
@Composable
private fun rememberAppSections(app: GemApp): List<AppSection> {
    val contacts by app.contacts.contacts.collectAsState()
    val apps by app.apps.apps.collectAsState()
    val links by app.chatLinks.store.items.collectAsState()
    val unreadable by app.chatLinks.store.unreadable.collectAsState()
    val returns = rememberReturns()
    // Starts from what was last found, never from nothing: a pivot shown a shorter list of pages
    // would forget which one the owner was on. Not keyed on the contacts, which reload on every
    // return and would scan twice.
    val reached by produceState(app.contactApps.reached, apps, returns) {
        val reach = app.contactApps.reach()
        val pkgs = (ChatApp.entries.flatMap { it.packages } + reach.keys).distinct()
        value = ContactApps.Reached(reach, pkgs.associateWith { app.contactApps.presence(it) }).also { app.contactApps.reached = it }
    }
    return remember(reached, contacts, links, unreadable, apps) {
        appSections(
            reached.reach,
            if (unreadable) emptyList() else links.orEmpty(),
            nameOf = { pkg -> entryOf(apps, pkg)?.label },
            installed = { pkg -> reached.presence[pkg] == AppPresence.Ready && entryOf(apps, pkg) != null },
            // Until the contacts are read there is nothing to hold the pages against.
            known = contacts.takeIf { it.isNotEmpty() }?.mapTo(HashSet()) { it.id },
        )
    }
}

@Composable
private fun ContactList(
    app: GemApp,
    contacts: List<Contact>,
    grouped: Boolean,
    empty: String?,
    onOpen: (Contact) -> Unit,
    // Rows after the people, so the letter index's places stay where they are.
    after: LazyListScope.() -> Unit = {},
) {
    val overlay = LocalOverlay.current
    val listState = rememberLazyListState()
    // Gathered by letter as the library lists are, so names the system sorts after Z (other
    // alphabets) join the one '#' group the index reaches. The starred page has no markers.
    val list = remember(contacts, grouped) {
        if (grouped) {
            lettered(contacts, Contact::name) { "c${it.id}" }
        } else {
            Lettered(contacts.map { LetterRow.Item(it, "c${it.id}") })
        }
    }
    val jump = rememberLetterJump(list, null, listState::requestScrollToItem)
    Box(Modifier.fillMaxSize()) {
        GemList(state = listState, empty = empty?.takeIf { contacts.isEmpty() }, index = grouped) {
            items(list.rows, key = { it.key }) { row ->
                when (row) {
                    is LetterRow.Header -> JumpMarker(row.letter, MarkerShape.Row, jump)
                    is LetterRow.Item -> {
                        val contact = row.item
                        // A picture row, as tall as a letter marker, so the list keeps one beat.
                        GemRow(
                            title = contact.name,
                            leading = { ContactPicture(app, contact, RowPictureLarge) },
                            pictureRow = true,
                            onLongClick = { contactActions(app, overlay, contact) },
                            quick = true,
                            onClick = { onOpen(contact) },
                        )
                    }
                }
            }
            after()
        }
        // The same index the library lists use, kept clear of the bottom bar as they are.
        if (grouped) LetterIndex(jump, Modifier.align(Alignment.CenterEnd).padding(bottom = listFoot()))
    }
}

/**
 * A contact's own picture, [size] units square, or their initial while they have none or it is
 * still being read; [large] reads the full picture rather than the small one. A picture already
 * read shows from the first frame, so rows scrolled back into view and a page opened again do not
 * flash the initial first.
 */
@Composable
fun ContactPicture(app: GemApp, contact: Contact, size: Float, large: Boolean = false) {
    // Kept by contact, so a slot handed another contact starts from that contact's own picture.
    // While the full picture is read, the small one the rows already read stands in for it.
    val photo = remember(contact.id, large) {
        val first = app.contacts.cachedPhoto(contact.id, large) ?: app.contacts.cachedPhoto(contact.id).takeIf { large }
        mutableStateOf(first?.bitmap)
    }
    // Read again whenever the pictures were let go; the one showing stays until the new one is in,
    // so coming back to the launcher does not flash the initial.
    val read by app.contacts.photosRead.collectAsState()
    LaunchedEffect(contact.id, large, read) {
        // Taken from what is kept when another row read it first, and asked of the provider otherwise.
        photo.value = app.contacts.photo(contact.id, large)
    }
    val shown = photo.value
    if (shown == null) {
        InitialTile(contact.name, size)
    } else {
        Image(shown, contentDescription = null, modifier = Modifier.size(gemUnits(size)), contentScale = ContentScale.Crop)
    }
}

/**
 * The dim line under a contact's name on their page: their first number, else their first
 * address, else nothing.
 */
internal fun identityLine(methods: ContactMethods?): String? =
    methods?.let { it.phones.firstOrNull()?.second ?: it.emails.firstOrNull()?.second }

/**
 * A contact's page: who it is (their picture, name and first number or address), a toolbar to
 * pin them to home and open their contact card, then call, text and email rows, then the ways
 * apps reach them (a chat or a call an app added to the contact, and the conversations apps offer
 * with them). The apps' ways are read again on each return, as an app may have changed them meanwhile.
 */
@Composable
fun ContactDetailScreen(app: GemApp, contact: Contact) {
    val methods by produceState<ContactMethods?>(null, contact.id) { value = app.contacts.methods(contact.id) }
    val returns = rememberReturns()
    val changed by app.shortcuts.changed.collectAsState()
    val apps by app.apps.apps.collectAsState()
    // Null until first read, so the page comes in whole; a later read keeps the old rows meanwhile.
    val appMethods by produceState<List<AppMethod>?>(null, contact.id, returns) { value = app.contactApps.of(contact.id) }
    val talks by produceState<List<Pair<AppEntry, ShortcutInfo>>?>(null, contact.id, changed, returns, apps) {
        value = withContext(Dispatchers.IO) {
            app.shortcuts.conversationsWith(contact.lookup, contact.id).mapNotNull { info -> entryOf(apps, info.`package`)?.let { it to info } }
        }
    }
    val pin = pinOf(contact)
    val mail = rememberMail(app)
    val overlay = LocalOverlay.current
    val context = LocalContext.current
    val loaded = methods
    val viaApps = appMethods
    val conversations = talks
    // The toolbar stands at once; the rows come in together once every part is read, fading in as one.
    IdentityPage(
        header = contact.name.lowercase(),
        name = contact.name,
        detail = identityLine(loaded),
        picture = { ContactPicture(app, contact, IdentityPicture, large = true) },
        loading = loaded == null || viaApps == null || conversations == null,
    ) {
        item(key = "toolbar") {
            val pinned = app.prefs.isPinned(pin)
            GemToolbar(
                listOf(
                    ToolbarAction(if (pinned) GemIcon.Remove else GemIcon.Add, if (pinned) "unpin from home" else "pin to home") { app.prefs.togglePin(pin) },
                    ToolbarAction(GemIcon.Open, "open contact card") { app.contacts.openCard(contact) },
                ),
            )
        }
        if (loaded == null || viaApps == null || conversations == null) return@IdentityPage
        for ((label, number) in loaded.phones) {
            item {
                GemRow("call $label", detail = number) { app.contacts.dial(number) }
            }
            item {
                GemRow("text $label", detail = number) { app.contacts.text(number) }
            }
        }
        for ((label, address) in loaded.emails) {
            item {
                // Held, each mail account offers to write to the address from it.
                GemRow(
                    "email $label",
                    detail = address,
                    onLongClick = mail.shown.takeIf { it.isNotEmpty() }?.let { accounts ->
                        { overlay.show(address, writeFromMenu(app, context, mail, accounts, address)) }
                    },
                ) { app.contacts.email(address) }
            }
        }
        for (method in viaApps) {
            item(key = "m${method.dataId}") { MethodRow(app, contact, method, viaApps) }
        }
        for ((entry, info) in conversations) {
            item(key = "s${entry.key}|${info.id}") { ConversationRow(app, entry, info) }
        }
    }
}

/**
 * The entries writing to [address] from [accounts], named with their apps: "write from" an
 * account where its app is told the sender, else "write in" the app, saying it picks the sender.
 * An entry whose app is gone stays, greyed, saying so.
 */
private fun writeFromMenu(app: GemApp, context: Context, mail: MailView, accounts: List<MailAccount>, address: String): List<MenuAction> =
    writeEntries(accounts, mail::label).map { (title, account) ->
        MenuAction(title, blocked = mail.missing(account)) { writeFrom(app, context, mail, account, address) }
    }
