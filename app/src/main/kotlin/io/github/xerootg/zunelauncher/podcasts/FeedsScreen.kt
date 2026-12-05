package io.github.xerootg.zunelauncher.podcasts

import androidx.compose.foundation.lazy.rememberLazyListState
import io.github.xerootg.zunelauncher.ui.AllLines
import io.github.xerootg.zunelauncher.ui.scrollBar
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import io.github.xerootg.zunelauncher.Screen
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.motion.zuneItem
import io.github.xerootg.zunelauncher.music.ListHeading
import io.github.xerootg.zunelauncher.music.countOf
import io.github.xerootg.zunelauncher.music.rememberMedia
import io.github.xerootg.zunelauncher.settings.FormNote
import io.github.xerootg.zunelauncher.sources.Account
import io.github.xerootg.zunelauncher.sources.ServerAddress
import io.github.xerootg.zunelauncher.sources.feeds.FeedSource
import io.github.xerootg.zunelauncher.sources.feeds.Subscribed
import io.github.xerootg.zunelauncher.ui.EntryKind
import io.github.xerootg.zunelauncher.ui.LocalOverlay
import io.github.xerootg.zunelauncher.ui.MenuAction
import io.github.xerootg.zunelauncher.ui.ZuneIcon
import io.github.xerootg.zunelauncher.ui.ZuneRow
import io.github.xerootg.zunelauncher.ui.ZuneScreen
import io.github.xerootg.zunelauncher.ui.ZuneTextBox
import io.github.xerootg.zunelauncher.ui.ZuneWideButton
import io.github.xerootg.zunelauncher.ui.zuneUnits
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * The podcasts subscribed to by feed address: a box to paste a new one into, the sync account
 * that keeps them in step with other apps, and every subscription with whether its feed could be
 * read last time. Holding or tapping a subscription offers to unsubscribe. Subscribing reads the
 * feed once first, and says in one line why when it is not one.
 */
@Composable
fun FeedsScreen(app: ZuneApp, open: (Screen) -> Unit) {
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

    ZuneScreen(FeedSource.LABEL) {
        val list = rememberLazyListState()
        LazyColumn(Modifier.fillMaxSize().imePadding().scrollBar(list), list, contentPadding = WindowInsets.navigationBars.asPaddingValues()) {
            item(key = "about") {
                FormNote("paste the address of a podcast's feed, or of its web page where the page names its feed", Modifier.zuneItem(0))
            }
            item(key = "address") {
                ZuneTextBox(address, { address = it; problem = null }, "feed address", Modifier.zuneItem(1), kind = EntryKind.Address)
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
                FormNote(line, Modifier.zuneItem(2))
            }
            item(key = "go") {
                Spacer(Modifier.height(zuneUnits(8f)))
                ZuneWideButton(ZuneIcon.Add, if (busy) "subscribing…" else "subscribe", Modifier.zuneItem(3), enabled = !busy && address.isNotBlank()) {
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
                ZuneRow(
                    sync?.label ?: "sync",
                    Modifier.zuneItem(4),
                    detail = sync?.summary(syncTrouble)
                        ?: "keep subscriptions and places in step with a gpodder sync server; tap to add one",
                        detailLines = AllLines,
                ) { open(Screen.Account(sync?.id, Account.GPODDER)) }
            }
            when {
                loaded == null -> Unit
                loaded.shows == null -> item(key = "unread") { FormNote(FeedSource.NOT_READ, Modifier.zuneItem(5)) }
                else -> item(key = "heading") { ListHeading(countOf(subscribed.size, "subscription", "subscriptions")) }
            }
            itemsIndexed(subscribed, key = { _, it -> it.url }) { index, feed ->
                val host = feed.url.toHttpUrlOrNull()?.host ?: feed.url
                val menu = { overlay.show(feed.title, listOf(MenuAction("unsubscribe") { scope.launch { problem = feeds.unsubscribe(feed.url) } })) }
                ZuneRow(
                    feed.title,
                    Modifier.zuneItem(index + 5),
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
