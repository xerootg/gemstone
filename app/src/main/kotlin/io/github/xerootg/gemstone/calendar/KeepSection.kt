package io.github.xerootg.gemstone.calendar

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.keep.KeepAccount
import io.github.xerootg.gemstone.keep.KeepItem
import io.github.xerootg.gemstone.keep.KeepLists
import io.github.xerootg.gemstone.keep.KeepNote
import io.github.xerootg.gemstone.ui.AllLines
import io.github.xerootg.gemstone.ui.GemRow
import io.github.xerootg.gemstone.ui.GemType
import io.github.xerootg.gemstone.ui.LocalPalette
import io.github.xerootg.gemstone.ui.NoteText
import io.github.xerootg.gemstone.ui.gemUnits
import io.github.xerootg.gemstone.ui.rememberPullDown
import io.github.xerootg.gemstone.ui.Status
import io.github.xerootg.gemstone.ui.TitleTone
import androidx.compose.ui.platform.LocalContext
import io.github.xerootg.gemstone.ui.GemIcon
import io.github.xerootg.gemstone.ui.GemToolbar
import io.github.xerootg.gemstone.ui.ToolbarAction

// How far a line indented under another in its checklist stands in, in units.
private const val IndentUnits = 16f

/**
 * The calendar's "lists": the owner's Google Keep notes and checklists, as the notes app orders
 * them. Each time the section comes into view ([shown]) and when its list is pulled down past its
 * top, what changed since the last read is read; never otherwise. A note opens with a tap: a
 * checklist to its lines, those still to do first and the ticked ones dimmed below, each ticked or
 * unticked with a tap; a note to its words. Without a sign-in it is one row that opens the sign-in
 * page ([openKeep]). Signed in or not, a toolbar at the top opens Google Keep itself. The notes are
 * shown on screen only.
 */
@Composable
internal fun KeepSection(app: GemApp, shown: Boolean, openKeep: () -> Unit) {
    val account = app.keepAccount
    val signIn by account.state.collectAsState()
    when (val now = signIn) {
        KeepAccount.State.Opening -> return
        is KeepAccount.State.SignedOut -> {
            SectionList {
                item(key = "toolbar") { KeepToolbar() }
                item {
                    GemRow(
                        title = "sign in to google keep",
                        detail = now.line ?: "your long-term lists from google keep show here, to read and tick off",
                        detailLines = AllLines,
                        onClick = openKeep,
                    )
                }
            }
            return
        }
        is KeepAccount.State.SignedIn -> Unit
    }
    val lists = app.keepLists
    val view by lists.view.collectAsState()
    LaunchedEffect(shown) {
        lists.showKept()
        if (shown) lists.refresh()
    }
    // The notes opened, by id; all shut when the page is opened again.
    var opened by remember { mutableStateOf(emptySet<String>()) }
    val pull = rememberPullDown(lists::refresh)
    SectionList(Modifier.nestedScroll(pull)) {
        item(key = "toolbar") { KeepToolbar() }
        view.line?.let { line -> item(key = "line") { Status(line, Modifier.semantics { liveRegion = LiveRegionMode.Polite }) } }
        val notes = view.notes
        when {
            notes.isNullOrEmpty() && view.reading -> item(key = "loading") { Status("loading", busy = true) }
            notes?.isEmpty() == true && view.line == null -> item(key = "empty") { Status("no notes or lists in google keep") }
        }
        for (note in notes.orEmpty()) {
            val open = note.id in opened
            item(key = "note/" + note.id) {
                NoteRow(note, open) { opened = if (open) opened - note.id else opened + note.id }
            }
            if (!open) continue
            if (note.isList) {
                for (line in note.items) item(key = "line/" + note.id + "/" + line.id) { LineRow(lists, line) }
            } else {
                item(key = "text/" + note.id) {
                    NoteText(note.text, GemType.InfoBody, Modifier.padding(start = gemUnits(8f), end = gemUnits(8f), bottom = gemUnits(16f)))
                }
            }
        }
    }
}

/** The lists' toolbar: Google Keep's own app, or keep.google.com without it. */
@Composable
private fun KeepToolbar() {
    val context = LocalContext.current
    GemToolbar(listOf(ToolbarAction(GemIcon.Open, "open google keep") { AppHandoff.Keep.open(context) }))
}

/**
 * A note or checklist: its title (or its first words, without one), what it holds, and whether it
 * is pinned. Screen readers hear it as something that opens and shuts.
 */
@Composable
private fun NoteRow(note: KeepNote, open: Boolean, toggle: () -> Unit) {
    val left = note.items.count { !it.checked }
    val held = if (note.isList) {
        if (note.items.isEmpty()) "empty list" else "$left to do, ${note.items.size - left} done"
    } else {
        note.text.lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty().ifEmpty { "empty note" }
    }
    GemRow(
        title = note.title.ifBlank { (note.items.firstOrNull()?.text ?: note.text).lineSequence().firstOrNull().orEmpty().ifBlank { "(no title)" } },
        modifier = Modifier.semantics {
            stateDescription = if (open) "open" else "shut"
            if (open) collapse { toggle(); true } else expand { toggle(); true }
        },
        detail = if (note.pinned) "pinned · $held" else held,
        detailLines = 1,
        onClick = toggle,
    )
}

/**
 * One line of a checklist. A tap ticks or unticks it in Google Keep; a ticked one is dimmed, its
 * line saying so, as nothing here draws boxes or ticks, and screen readers hear it as a check box. A tick that does
 * not go through is undone, with one line above the lists saying so.
 */
@Composable
private fun LineRow(lists: KeepLists, line: KeepItem) {
    val palette = LocalPalette.current
    GemRow(
        title = line.text.ifBlank { "(empty)" },
        modifier = Modifier
            .padding(start = gemUnits(if (line.indented) IndentUnits else 0f))
            .semantics {
                role = Role.Checkbox
                toggleableState = ToggleableState(line.checked)
            },
        detail = if (line.checked) "done" else "to do",
        tone = if (line.checked) TitleTone.Dim else TitleTone.Full,
    ) { lists.setChecked(line.id, !line.checked) }
}
