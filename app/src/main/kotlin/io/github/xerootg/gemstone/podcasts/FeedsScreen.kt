package io.github.xerootg.gemstone.podcasts

import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import io.github.xerootg.gemstone.ui.AllLines
import io.github.xerootg.gemstone.ui.scrollBar
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import io.github.xerootg.gemstone.Screen
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.music.ListHeading
import io.github.xerootg.gemstone.music.countOf
import io.github.xerootg.gemstone.music.rememberMedia
import io.github.xerootg.gemstone.settings.FormNote
import io.github.xerootg.gemstone.sources.Account
import io.github.xerootg.gemstone.sources.ServerAddress
import io.github.xerootg.gemstone.sources.feeds.FeedSource
import io.github.xerootg.gemstone.sources.feeds.Subscribed
import io.github.xerootg.gemstone.sources.gpodder.NextcloudPodcasts
import io.github.xerootg.gemstone.ui.EntryKind
import io.github.xerootg.gemstone.ui.LocalOverlay
import io.github.xerootg.gemstone.ui.MenuAction
import io.github.xerootg.gemstone.ui.GemIcon
import io.github.xerootg.gemstone.ui.GemRow
import io.github.xerootg.gemstone.ui.GemScreen
import io.github.xerootg.gemstone.ui.GemTextBox
import io.github.xerootg.gemstone.ui.GemWideButton
import io.github.xerootg.gemstone.ui.gemUnits
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * The podcasts subscribed to by feed address: a box to paste a new one into, the sync account
 * that keeps them in step with other apps (a gpodder server, or the Nextcloud account, chosen
 * here with one tap), and every subscription with whether its feed could be
 * read last time. Holding or tapping a subscription offers to unsubscribe. Subscribing reads the
 * feed once first, and says in one line why when it is not one.
 */
@Composable
fun FeedsScreen(app: GemApp, open: (Screen) -> Unit) {
    val feeds = app.sources.feeds
    val accounts by app.sources.accounts.collectAsState()
    val servers by app.sources.servers.collectAsState()
    val troubles by feeds.troubles.collectAsState()
    // Null while still being read, so the count is not shown as none before it is known.
    val loaded = rememberMedia(feeds) { Listed(feeds.subscribed()) }
    val subscribed = loaded?.shows.orEmpty()
    val overlay = LocalOverlay.current
    val scope = rememberCoroutineScope()
    var address by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val sync = accounts.firstOrNull { it.kind == Account.GPODDER }
    val syncTrouble = sync?.let { servers[it.id] }?.access?.collectAsState()?.value?.trouble
    // Whether Nextcloud keeps the podcasts in step now, so the gpodder account waits.
    val nextcloudSyncing = NextcloudPodcasts.ID in servers

    GemScreen(FeedSource.LABEL) {
        val list = rememberLazyListState()
        LazyColumn(Modifier.fillMaxSize().imePadding().scrollBar(list), list, contentPadding = WindowInsets.navigationBars.asPaddingValues()) {
            item(key = "about") {
                FormNote("paste the address of a podcast's feed, or of its web page where the page names its feed")
            }
            item(key = "address") {
                GemTextBox(address, { address = it; problem = null }, "feed address", kind = EntryKind.Address)
            }
            item(key = "status") {
                // Always present, so the button does not jump: why subscribing failed, a warning
                // about a plain address, or what is still needed.
                val line = problem ?: when {
                    busy -> ""
                    address.isBlank() -> "type or paste a feed address to subscribe"
                    ServerAddress.isPlain(address) -> "not https: what you listen to crosses the network unencrypted"
                    else -> ""
                }
                FormNote(line)
            }
            item(key = "go") {
                Spacer(Modifier.height(gemUnits(8f)))
                GemWideButton(GemIcon.Add, if (busy) "subscribing…" else "subscribe", enabled = !busy && address.isNotBlank()) {
                    busy = true
                    problem = null
                    scope.launch {
                        problem = feeds.subscribe(address)
                        busy = false
                        if (problem == null) address = ""
                    }
                }
            }
            item(key = "sync") {
                GemRow(
                    sync?.label ?: "sync",
                    detail = when {
                        sync == null -> "keep subscriptions and places in step with a gpodder sync server; tap to add one"
                        nextcloudSyncing -> "${sync.summary(null)} · waiting while nextcloud keeps podcasts in step"
                        else -> sync.summary(syncTrouble)
                    },
                    detailLines = AllLines,
                ) { open(Screen.Account(sync?.id, Account.GPODDER)) }
            }
            item(key = "nextcloud") { NextcloudSyncRow(app, sync) }
            when {
                loaded == null -> Unit
                loaded.shows == null -> item(key = "unread") { FormNote(FeedSource.NOT_READ) }
                else -> item(key = "heading") { ListHeading(countOf(subscribed.size, "subscription", "subscriptions")) }
            }
            items(subscribed, key = { it.url }) { feed ->
                val host = feed.url.toHttpUrlOrNull()?.host ?: feed.url
                val menu = { overlay.show(feed.title, listOf(MenuAction("unsubscribe") { scope.launch { problem = feeds.unsubscribe(feed.url) } })) }
                GemRow(
                    feed.title,
                    detail = troubles[feed.url]?.let { "$host · ${FeedSource.lineFor(it)}" } ?: host,
                    onLongClick = menu,
                    onClick = menu,
                )
            }
        }
    }
}

/** The subscriptions as read for the page: null when the phone's storage could not be read. */
private class Listed(val shows: List<Subscribed>?)
