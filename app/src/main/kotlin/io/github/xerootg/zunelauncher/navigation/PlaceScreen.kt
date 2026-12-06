package io.github.xerootg.zunelauncher.navigation

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.motion.LocalBack
import io.github.xerootg.zunelauncher.motion.zuneItem
import io.github.xerootg.zunelauncher.settings.FormNote
import io.github.xerootg.zunelauncher.ui.EntryKind
import io.github.xerootg.zunelauncher.ui.ZuneIcon
import io.github.xerootg.zunelauncher.ui.ZuneScreen
import io.github.xerootg.zunelauncher.ui.ZuneTextBox
import io.github.xerootg.zunelauncher.ui.ZuneWideButton
import io.github.xerootg.zunelauncher.ui.zuneUnits

/**
 * Adding a place when [id] is null, its name filled in with [suggested]; otherwise changing the
 * saved place [id]. A name and an address or a pair of coordinates, kept exactly as typed:
 * nothing is looked up, and the navigation app is handed the text when the place is tapped.
 */
@Composable
fun PlaceScreen(app: ZuneApp, id: String?, suggested: String) {
    val existing = remember(id) { app.places.places.value.firstOrNull { it.id == id } }
    val back = LocalBack.current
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

    ZuneScreen(existing?.name ?: "add a place") {
        LazyColumn(Modifier.fillMaxSize().imePadding(), contentPadding = WindowInsets.navigationBars.asPaddingValues()) {
            item(key = "about") {
                FormNote("kept on this phone and handed as typed to the app you go with when you tap the place", Modifier.zuneItem(0))
            }
            item(key = "name") {
                ZuneTextBox(name, { name = it }, "name", Modifier.zuneItem(1), kind = EntryKind.Line)
            }
            item(key = "gap") { Spacer(Modifier.height(zuneUnits(8f))) }
            item(key = "address") {
                ZuneTextBox(address, { address = it }, "address, or latitude, longitude", Modifier.zuneItem(2), kind = EntryKind.Location)
            }
            item(key = "reading") {
                // Always present, so the button does not jump as the address is typed.
                FormNote(missing ?: reading, Modifier.zuneItem(3))
            }
            item(key = "go") {
                Spacer(Modifier.height(zuneUnits(8f)))
                ZuneWideButton(ZuneIcon.Add, "save", Modifier.zuneItem(4), enabled = missing == null) {
                    if (existing == null) app.places.add(name, address) else app.places.edit(existing.id, name, address)
                    back()
                }
            }
        }
    }
}
