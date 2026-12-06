package io.github.xerootg.zunelauncher.automation

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import io.github.xerootg.zunelauncher.Screen
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.motion.zuneItem
import io.github.xerootg.zunelauncher.music.EmptyLine
import io.github.xerootg.zunelauncher.music.LoadingLine
import io.github.xerootg.zunelauncher.settings.SettingPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The rows of a source with no page of its own: what its provider lists, each through
 * [ActionRow] with its live state or its kind under it, and pin to home and the way to settings,
 * automation, in the hold menu. Read when the section opens; a source not set up yet says so.
 */
@Composable
fun GenericSection(app: ZuneApp, source: ActionSource, focus: String?, open: (Screen) -> Unit, onConfirm: (Confirmation) -> Unit) {
    val provider = source.provider ?: return EmptyLine("not set up yet")
    var listing by remember(provider) { mutableStateOf<Listing?>(null) }
    LaunchedEffect(provider) { listing = withContext(Dispatchers.IO) { provider.actions() } }
    when (val now = listing) {
        null -> LoadingLine()
        is Listing.Failed -> EmptyLine(now.line)
        is Listing.Listed -> {
            val focused = now.actions.indexOfFirst { it.id == focus }
            val state = rememberLazyListState(initialFirstVisibleItemIndex = focused.coerceAtLeast(0))
            LazyColumn(Modifier.fillMaxSize(), state, contentPadding = WindowInsets.navigationBars.asPaddingValues()) {
                if (now.actions.isEmpty()) item(key = "none") { EmptyLine("nothing offered yet") }
                itemsIndexed(now.actions, key = { _, it -> it.id }) { index, action ->
                    ActionRow(app, action, Modifier.zuneItem(index), action.state ?: action.kind, listOf(pinEntry(app, action), settingsEntry(open, Screen.Setting(SettingPage.Automation))), onConfirm)
                }
            }
        }
    }
}
