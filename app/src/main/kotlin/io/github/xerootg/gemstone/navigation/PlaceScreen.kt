package io.github.xerootg.gemstone.navigation

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.motion.LocalBack
import io.github.xerootg.gemstone.motion.gemItem
import io.github.xerootg.gemstone.settings.FormNote
import io.github.xerootg.gemstone.ui.EntryKind
import io.github.xerootg.gemstone.ui.GemIcon
import io.github.xerootg.gemstone.ui.GemRow
import io.github.xerootg.gemstone.ui.LocalOverlay
import io.github.xerootg.gemstone.ui.GemScreen
import io.github.xerootg.gemstone.ui.GemTextBox
import io.github.xerootg.gemstone.ui.GemWideButton
import io.github.xerootg.gemstone.ui.gemUnits

/**
 * Adding a place when [id] is null, its name filled in with [suggested]; otherwise changing the
 * saved place [id]. A name and an address or a pair of coordinates, kept exactly as typed:
 * nothing is looked up, and the navigation app is handed the text when the place is tapped.
 * A saved place also lists every way the chosen apps offer, each to pin to home or add to the
 * navigation page.
 */
@Composable
fun PlaceScreen(app: GemApp, id: String?, suggested: String) {
    val existing = remember(id) { app.places.places.value.firstOrNull { it.id == id } }
    val back = LocalBack.current
    val overlay = LocalOverlay.current
    val nav = rememberNavigation(app, wanted = existing != null)
    val quickWays by app.places.quickWays.collectAsState()
    var name by remember { mutableStateOf(existing?.name ?: suggested) }
    var address by remember { mutableStateOf(existing?.address.orEmpty()) }
    val missing = when {
        name.isBlank() -> "type a name for the place"
        address.isBlank() -> "type an address or coordinates"
        else -> null
    }
    // Said under the address once something is typed, so the owner sees how it will be read.
    val reading = when {
        address.isBlank() -> ""
        destinationOf(address) is Destination.Point -> "read as coordinates: latitude, then longitude"
        else -> "read as an address, for the app to find"
    }

    GemScreen(existing?.name ?: "add a place") {
        LazyColumn(Modifier.fillMaxSize().imePadding(), contentPadding = WindowInsets.navigationBars.asPaddingValues()) {
            item(key = "about") {
                FormNote("kept on this phone and handed as typed to the app you go with when you tap the place", Modifier.gemItem(0))
            }
            item(key = "name") {
                GemTextBox(name, { name = it }, "name", Modifier.gemItem(1), kind = EntryKind.Line)
            }
            item(key = "gap") { Spacer(Modifier.height(gemUnits(8f))) }
            item(key = "address") {
                GemTextBox(address, { address = it }, "address, or latitude, longitude", Modifier.gemItem(2), kind = EntryKind.Location)
            }
            item(key = "reading") {
                // Always present, so the button does not jump as the address is typed.
                FormNote(missing ?: reading, Modifier.gemItem(3))
            }
            item(key = "go") {
                Spacer(Modifier.height(gemUnits(8f)))
                GemWideButton(GemIcon.Add, "save", Modifier.gemItem(4), enabled = missing == null) {
                    if (existing == null) {
                        app.places.add(name, address)
                    } else {
                        app.places.edit(existing.id, name, address)
                        app.prefs.updatePins { renamedPin(it, existing.id, name.trim()) }
                    }
                    back()
                }
            }
            if (existing != null && nav.ways.isNotEmpty()) {
                item(key = "ways") {
                    FormNote("pin a way to home, or add it to navigation", Modifier.gemItem(5).padding(top = gemUnits(16f)))
                }
                itemsIndexed(nav.ways, key = { _, it -> it.key }) { index, way ->
                    val pin = wayPin(existing, way, nav.entry(way)?.label ?: way.pkg)
                    val added = quickWays.any { it.identity == pin.identity }
                    GemRow(
                        nav.label(way),
                        Modifier.gemItem(index + 6),
                        detail = wayKeptLine(app.prefs.isPinned(pin), added),
                    ) { showWayChoices(app, overlay, nav, existing, way) }
                }
            }
        }
    }
}
