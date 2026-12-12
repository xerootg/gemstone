package io.github.xerootg.gemstone.automation

import io.github.xerootg.gemstone.ui.GemList
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import io.github.xerootg.gemstone.Screen
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.settings.SettingPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The rows of a source with no page of its own: what its provider lists, each through
 * [ActionRow] with its live state or its kind under it, and pin to home and the way to settings,
 * automation, in the hold menu. Read when the section opens; a source not set up yet says so.
 */
@Composable
fun GenericSection(app: GemApp, source: ActionSource, focus: String?, open: (Screen) -> Unit, onConfirm: (Confirmation) -> Unit) {
    val provider = source.provider ?: return GemList(empty = "not set up yet")
    var listing by remember(provider) { mutableStateOf<Listing?>(null) }
    LaunchedEffect(provider) { listing = withContext(Dispatchers.IO) { provider.actions() } }
    val listed = listing as? Listing.Listed
    val focused = listed?.actions.orEmpty().indexOfFirst { it.id == focus }
    val state = rememberLazyListState()
    // Once the actions first arrive, the one opened from a pin is brought into view; after that
    // (a turn of the phone, the app brought back) the list keeps the place it was left at.
    var jumped by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(listed != null) {
        if (listed == null || jumped) return@LaunchedEffect
        if (focused >= 0) state.requestScrollToItem(focused)
        jumped = true
    }
    val empty = when (val now = listing) {
        is Listing.Failed -> now.line
        is Listing.Listed -> "nothing offered yet".takeIf { now.actions.isEmpty() }
        null -> null
    }
    GemList(state = state, loading = listing == null, empty = empty) {
        items(listed?.actions.orEmpty(), key = { it.id }) { action ->
            ActionRow(app, action, action.state ?: action.kind, listOf(pinEntry(app, action), settingsEntry(open, Screen.Setting(SettingPage.Automation))), onConfirm)
        }
    }
}
