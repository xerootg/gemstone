package io.github.xerootg.gemstone.apps

import android.content.pm.ShortcutInfo
import android.os.Process
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import io.github.xerootg.gemstone.contacts.entryOf
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.LocalOpen
import io.github.xerootg.gemstone.Screen
import io.github.xerootg.gemstone.chats.ADD
import io.github.xerootg.gemstone.chats.ADD_DETAIL
import io.github.xerootg.gemstone.chats.ChatApp
import io.github.xerootg.gemstone.chats.ChatLinkRow
import io.github.xerootg.gemstone.chats.ChatLinks
import io.github.xerootg.gemstone.ui.rememberReturns
import io.github.xerootg.gemstone.contacts.ConversationRow
import io.github.xerootg.gemstone.motion.gemItem
import io.github.xerootg.gemstone.music.EmptyLine
import io.github.xerootg.gemstone.music.LoadingLine
import io.github.xerootg.gemstone.ui.GemRow
import io.github.xerootg.gemstone.ui.GemScreen
import io.github.xerootg.gemstone.ui.scrollBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * An app's conversations: first, for a chat app whose links can be pinned (see [ChatApp]), the
 * conversation links the owner saved for it, in their order, then the conversations the app
 * offers (see [io.github.xerootg.gemstone.data.Conversations]), the most recent first, each
 * opening straight into it on a tap and pinned to home from a hold; last, for such an app, a row
 * to add a link. The offered ones are read off the main thread, again when the app changes its
 * shortcuts and on each return; only the home app can read them, so otherwise a line says so
 * where they would be.
 */
@Composable
fun ConversationsScreen(app: GemApp, appKey: String) {
    val apps by app.apps.apps.collectAsState()
    val changed by app.shortcuts.changed.collectAsState()
    val returns = rememberReturns()
    val entry = apps.firstOrNull { it.key == appKey }
    // Links open and pin in the owner's own profile, so a work profile's copy of the app lists none.
    val chatApp = entry?.takeIf { it.user == Process.myUserHandle() }?.let { ChatApp.byPackage(it.component.packageName) }
    // Followed so a link saved, edited or removed elsewhere shows here at once.
    val saved by app.chatLinks.store.items.collectAsState()
    val unreadable by app.chatLinks.store.unreadable.collectAsState()
    LaunchedEffect(Unit) { app.chatLinks.load() }
    // Null while reading; inside, null when this launcher may not read them.
    val read by produceState<Read?>(null, entry, changed, returns) {
        value = withContext(Dispatchers.IO) { Read(entry?.takeIf { app.shortcuts.available }?.let(app.shortcuts::conversations)) }
    }
    val open = LocalOpen.current
    GemScreen("conversations") {
        if (entry == null) return@GemScreen EmptyLine("this app is no longer on the phone")
        val found = read ?: return@GemScreen LoadingLine()
        // Each of an app's packages lists only its own links, so each opens where it shows.
        val links = if (chatApp == null || saved == null) emptyList() else app.chatLinks.of(chatApp, entry.component.packageName) { entryOf(apps, it) != null }
        val offered = found.list.orEmpty()
        if (chatApp == null) {
            if (found.list == null) return@GemScreen EmptyLine(shortcutBlockedLine(ShortcutState.NotHome, null).orEmpty())
            if (offered.isEmpty()) return@GemScreen EmptyLine("${entry.label} offers no conversations just now")
        }
        // Said where the offered ones would be: why they cannot be read, or why the links cannot.
        val note = when {
            unreadable && chatApp != null -> ChatLinks.UNREADABLE
            found.list == null -> shortcutBlockedLine(ShortcutState.NotHome, null)
            else -> null
        }
        val state = rememberLazyListState()
        LazyColumn(Modifier.fillMaxSize().scrollBar(state), state, contentPadding = WindowInsets.navigationBars.asPaddingValues()) {
            itemsIndexed(links, key = { _, link -> "link/" + link.id }) { index, link ->
                ChatLinkRow(app, link, entry, Modifier.gemItem(index))
            }
            // Each kind of row keyed apart, as an app may name a shortcut anything, "add" included.
            itemsIndexed(offered, key = { _, info -> "offered/" + info.id }) { index, info ->
                ConversationRow(app, entry, info, Modifier.gemItem(links.size + index), showApp = false)
            }
            val after = links.size + offered.size
            if (note != null) item(key = "note") { EmptyLine(note, Modifier.gemItem(after)) }
            if (chatApp != null) {
                item(key = "add") {
                    GemRow(ADD, Modifier.gemItem(after + 1), detail = ADD_DETAIL) { open(Screen.ChatLinkForm(null, pkg = entry.component.packageName)) }
                }
            }
        }
    }
}

/** The conversations as read; [list] is null when this launcher may not read them. */
private class Read(val list: List<ShortcutInfo>?)
