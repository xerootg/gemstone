package io.github.xerootg.gemstone.email

import android.os.Process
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.data.AppEntry
import io.github.xerootg.gemstone.motion.LocalBack
import io.github.xerootg.gemstone.motion.gemItem
import io.github.xerootg.gemstone.settings.FormNote
import io.github.xerootg.gemstone.settings.SettingRow
import io.github.xerootg.gemstone.ui.EntryKind
import io.github.xerootg.gemstone.ui.GemIcon
import io.github.xerootg.gemstone.ui.GemScreen
import io.github.xerootg.gemstone.ui.GemTextBox
import io.github.xerootg.gemstone.ui.GemWideButton
import io.github.xerootg.gemstone.ui.gemUnits

/**
 * Adding a mail account by hand when [id] is null: the app it lives in, the account as that app
 * names it (which its notifications are matched by) and the name to show. Otherwise renaming the
 * saved account [id]. Only names and addresses are kept; nothing is checked with the app.
 */
@Composable
fun MailAccountFormScreen(app: GemApp, id: String?) {
    val existing = remember(id) { app.mail.accounts.value.firstOrNull { it.id == id } }
    val back = LocalBack.current
    val context = LocalContext.current
    val apps by app.apps.apps.collectAsState()
    val writers = remember(apps) { mailWriters(context) }
    val choices = remember(apps, writers) { mailAppChoices(apps, writers) }
    // Kept should the launcher be recreated while the form is open. The app is picked once the
    // apps list has arrived, as it may still be empty on the first frame.
    var pkg by rememberSaveable { mutableStateOf(existing?.pkg) }
    var match by rememberSaveable { mutableStateOf(existing?.match.orEmpty()) }
    var name by rememberSaveable { mutableStateOf(existing?.name.orEmpty()) }
    LaunchedEffect(choices) {
        if (pkg == null) pkg = choices.firstOrNull()?.component?.packageName
    }
    val chosen = pkg
    val label = choices.firstOrNull { it.component.packageName == chosen }?.label?.lowercase() ?: chosen?.let { MailApp.of(it).label }.orEmpty()
    val missing = when {
        chosen == null -> "no mail app is installed"
        existing == null && match.isBlank() -> "type the account as $label names it"
        else -> null
    }

    GemScreen(existing?.name ?: "add an account") {
        LazyColumn(Modifier.fillMaxSize().imePadding(), contentPadding = WindowInsets.navigationBars.asPaddingValues()) {
            item(key = "about") {
                val about = if (existing != null) {
                    "the name the email page shows; $label names this account ${existing.match}"
                } else {
                    "kept on this phone with the other settings: the account's name and address, never a password or any mail"
                }
                FormNote(about, Modifier.gemItem(0))
            }
            var slot = 1
            if (existing == null) {
                val from = slot
                itemsIndexed(choices, key = { _, it -> it.key }) { index, entry ->
                    val each = entry.component.packageName
                    SettingRow(entry.label.lowercase(), Modifier.gemItem(from + index), selected = each == pkg) { pkg = each }
                }
                slot += choices.size
                val at = slot++
                item(key = "match") {
                    GemTextBox(match, { match = it }, matchPrompt(chosen?.let(MailApp::of), label), Modifier.gemItem(at), kind = EntryKind.Name)
                }
                item(key = "gap") { Spacer(Modifier.height(gemUnits(8f))) }
            }
            val nameAt = slot++
            item(key = "name") {
                GemTextBox(name, { name = it }, "name shown, such as personal", Modifier.gemItem(nameAt), kind = EntryKind.Label)
            }
            val noteAt = slot++
            item(key = "missing") {
                // Always present, so the button does not jump as the form is filled in.
                FormNote(missing.orEmpty(), Modifier.gemItem(noteAt))
            }
            val goAt = slot
            item(key = "go") {
                GemWideButton(if (existing != null) GemIcon.Done else GemIcon.Add, "save", Modifier.gemItem(goAt), enabled = missing == null) {
                    if (existing != null) {
                        app.mail.rename(existing.id, name)
                    } else if (chosen != null) {
                        app.mail.add(chosen, name, match)
                    }
                    back()
                }
            }
        }
    }
}

/** What the account box asks for: how [app] names an account, which is what its notifications say. */
private fun matchPrompt(app: MailApp?, label: String): String = when (app) {
    MailApp.K9, MailApp.Thunderbird -> "the account's name in $label, or its address"
    null -> "the account"
    else -> "the account's address in $label"
}

/**
 * The apps an account can be added for, each once from the owner's own profile: the known mail
 * apps first, in the page's order, then every other app that takes a mail address, by name.
 */
private fun mailAppChoices(apps: List<AppEntry>, writers: Set<String>): List<AppEntry> {
    val own = apps.filter { it.user == Process.myUserHandle() }.distinctBy { it.component.packageName }
    val known = MailApp.knownPackages.mapNotNull { pkg -> own.firstOrNull { it.component.packageName == pkg } }
    val others = own.filter { it.component.packageName in writers && it.component.packageName !in MailApp.knownPackages }.sortedBy { it.label.lowercase() }
    return known + others
}
