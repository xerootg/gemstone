package io.github.xerootg.zunelauncher.apps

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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.data.AppChoices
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
 * The launcher's own name for the app [key], filled in with the name it shows now. Saving an
 * empty name gives the app back its own. Nothing about the app itself changes.
 */
@Composable
fun RenameAppScreen(app: ZuneApp, key: String) {
    val apps by app.apps.apps.collectAsState()
    val entry = apps.firstOrNull { it.key == key }
    val back = LocalBack.current
    var name by remember { mutableStateOf(entry?.label.orEmpty()) }
    ZuneScreen("rename") {
        LazyColumn(Modifier.fillMaxSize().imePadding(), contentPadding = WindowInsets.navigationBars.asPaddingValues()) {
            item(key = "about") {
                FormNote(
                    if (entry == null) "this app is no longer installed" else "the name this launcher shows for ${entry.ownLabel}. the app itself is not changed.",
                    Modifier.zuneItem(0),
                )
            }
            if (entry != null) {
                item(key = "empty") { FormNote("leave it empty for the app's own name.", Modifier.zuneItem(1)) }
            }
            item(key = "name") {
                // The prompt shows only while the box is empty, and it starts filled: a screen
                // reader is told what the box is for here.
                val described = Modifier.semantics { contentDescription = "name for ${entry?.ownLabel ?: "this app"}" }
                ZuneTextBox(name, { name = it }, entry?.ownLabel ?: "name", Modifier.zuneItem(2).then(described), kind = EntryKind.Label)
            }
            item(key = "go") {
                Spacer(Modifier.height(zuneUnits(8f)))
                ZuneWideButton(ZuneIcon.Add, "save", Modifier.zuneItem(3), enabled = entry != null) {
                    if (entry != null) app.prefs.renameApp(key, AppChoices.cleanName(name, entry.ownLabel))
                    back()
                }
            }
        }
    }
}
