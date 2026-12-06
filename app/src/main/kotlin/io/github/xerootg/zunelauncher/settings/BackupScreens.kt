package io.github.xerootg.zunelauncher.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import io.github.xerootg.zunelauncher.Screen
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.backup.Applied
import io.github.xerootg.zunelauncher.backup.BackupSummary
import io.github.xerootg.zunelauncher.backup.Passphrase
import io.github.xerootg.zunelauncher.backup.Restore
import io.github.xerootg.zunelauncher.backup.Snapshot
import io.github.xerootg.zunelauncher.backup.exportName
import io.github.xerootg.zunelauncher.backup.readDocument
import io.github.xerootg.zunelauncher.backup.removeDocument
import io.github.xerootg.zunelauncher.backup.restartLauncher
import io.github.xerootg.zunelauncher.backup.writeDocument
import io.github.xerootg.zunelauncher.data.Pin
import io.github.xerootg.zunelauncher.motion.zuneItem
import io.github.xerootg.zunelauncher.ui.EntryKind
import io.github.xerootg.zunelauncher.ui.ZuneIcon
import io.github.xerootg.zunelauncher.ui.ZuneScreen
import io.github.xerootg.zunelauncher.ui.ZuneTextBox
import io.github.xerootg.zunelauncher.ui.ZuneWideButton
import io.github.xerootg.zunelauncher.ui.listFoot
import io.github.xerootg.zunelauncher.ui.scrollBar
import io.github.xerootg.zunelauncher.ui.zuneUnits
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The backup page: how an import just ended, if one did, what an export is, then the two ways through it. */
@Composable
internal fun ColumnScope.BackupSettings(app: ZuneApp, open: (Screen) -> Unit) {
    when (app.imported) {
        Applied.Done -> {
            val chosen by app.automation.appShortcuts.store.items.collectAsState()
            val shortcuts = app.prefs.pins.any { it is Pin.Shortcut } || !chosen.isNullOrEmpty()
            SettingHint(
                listOfNotNull(
                    "settings imported.",
                    FontsLeftOut.takeIf { app.prefs.ownFonts },
                    ShortcutsPinnedAgain.takeIf { shortcuts },
                ).joinToString(" "),
            )
        }
        Applied.Dropped -> SettingHint("the import could not be finished: some settings may still be from before it. import the file again.")
        Applied.Retrying -> SettingHint("the import could not be finished this time: it is tried again when the launcher next starts.")
        null -> Unit
    }
    if (app.imported != null) Spacer(Modifier.height(zuneUnits(8f)))
    SettingHint("an export holds every setting, server sign-in and automation action, sealed with a passphrase you choose. it goes only where you save it.")
    Spacer(Modifier.height(zuneUnits(8f)))
    SettingRow("export settings", detail = "to a file, sealed with a passphrase") { open(Screen.BackupExport) }
    SettingRow("import settings", detail = "from an exported file, replacing what is set up here") { open(Screen.BackupImport) }
}

/**
 * Exporting: the passphrase typed twice, with a line on how hard it is to guess, then the file
 * sealed and only then the place to save it chosen, so nothing is created that could not be
 * filled. What is typed lives only in this page's memory, is never kept through a rebuild of the
 * page, and is dropped once the file is saved; the sealed bytes wait in memory while the place
 * is chosen.
 */
@Composable
fun ExportScreen(app: ZuneApp) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var typed by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var said by remember { mutableStateOf<String?>(null) }
    var sealed by remember { mutableStateOf<Pair<ByteArray, Int>?>(null) }
    val problem = Passphrase.problem(typed, again)

    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(FILE_TYPE)) { uri ->
        val (bytes, leftOut) = sealed ?: run {
            // The launcher was closed while the place was chosen, and the sealed file went with
            // it: the empty document the picker made is removed rather than left looking saved.
            busy = false
            if (uri != null) {
                scope.launch(Dispatchers.IO + NonCancellable) { removeDocument(context, uri) }
                said = "not saved: the launcher closed while the place was chosen. save again"
            }
            return@rememberLauncherForActivityResult
        }
        sealed = null
        if (uri == null) {
            busy = false
            said = "not saved: no place was chosen"
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            val written = withContext(Dispatchers.IO + NonCancellable) { writeDocument(context, uri, bytes) }
            busy = false
            if (written) {
                typed = ""
                again = ""
            }
            said = when {
                !written -> "could not write the file there: nothing was saved"
                leftOut > 0 -> "saved, but ${if (leftOut == 1) "one sealed setting" else "$leftOut sealed settings"} could not be opened on this phone and stayed out of the file."
                else -> "saved. keep the passphrase safe: without it the file cannot be opened."
            }
        }
    }

    ZuneScreen("export", contentTop = SettingsTop) {
        FormList {
            item(key = "about") {
                FormNote("choose a passphrase to seal the file with. the file cannot be opened without it, and it cannot be recovered.", Modifier.zuneItem(0))
            }
            item(key = "typed") {
                ZuneTextBox(typed, { typed = it; said = null }, "passphrase", Modifier.zuneItem(1), kind = EntryKind.Secret)
            }
            item(key = "again") {
                ZuneTextBox(again, { again = it; said = null }, "the passphrase again", Modifier.zuneItem(2), kind = EntryKind.Secret)
            }
            item(key = "hint") { FormNote(Passphrase.hint(typed), Modifier.zuneItem(3)) }
            item(key = "status") {
                // Always present, so the button stays put as the lines change; what the hint
                // already says about the passphrase is not said again here.
                StatusNote(said ?: problem.takeUnless { busy || Passphrase.weak(typed) }.orEmpty(), Modifier.zuneItem(4))
            }
            item(key = "go") {
                Spacer(Modifier.height(zuneUnits(8f)))
                ZuneWideButton(ZuneIcon.Remove, if (busy) "sealing…" else "save to a file", Modifier.zuneItem(5), enabled = !busy && problem == null) {
                    busy = true
                    said = null
                    val passphrase = typed.toCharArray()
                    scope.launch {
                        // Anything at all, running out of memory too, is one line: the launcher is
                        // the home screen and must not fall over.
                        val exported = try {
                            withContext(Dispatchers.Default) { app.backup.export(passphrase) }
                        } catch (e: Throwable) {
                            null
                        } finally {
                            passphrase.fill('\u0000')
                        }
                        if (exported == null) {
                            busy = false
                            said = "this phone could not seal the file: nothing was saved"
                            return@launch
                        }
                        sealed = exported.bytes to exported.leftOut
                        save.launch(exportName())
                    }
                }
            }
        }
    }
}

/** Where an import stands. */
private sealed interface ImportStep {
    data object Pick : ImportStep

    /** A file was read; its passphrase is asked for. */
    class Locked(val file: ByteArray) : ImportStep

    /** The file is open: what it would put in place is shown, waiting for the owner's word. */
    class Open(val snapshot: Snapshot, val lines: List<String>, val ownFonts: Boolean, val shortcuts: Boolean) : ImportStep
}

/**
 * Importing: the file chosen, its passphrase typed, then one screen of what it would put in
 * place, counted by area with no secret shown, and a confirm that replaces what is here and
 * restarts the launcher. Until that confirm nothing on the phone changes; a wrong passphrase or a
 * damaged file is one line. The opened settings live only in this page's memory.
 */
@Composable
fun ImportScreen(app: ZuneApp) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf<ImportStep>(ImportStep.Pick) }
    var typed by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var said by remember { mutableStateOf<String?>(null) }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        said = null
        scope.launch {
            val file = withContext(Dispatchers.IO) { readDocument(context, uri) }
            busy = false
            if (file == null) said = "the file could not be read, or is far too large to be a settings file: nothing was changed" else step = ImportStep.Locked(file)
        }
    }

    ZuneScreen("import", contentTop = SettingsTop) {
        FormList {
            when (val now = step) {
                ImportStep.Pick -> {
                    item(key = "about") {
                        FormNote("choose a file exported from this launcher, on this phone or another, by this build or another.", Modifier.zuneItem(0))
                    }
                    item(key = "status") { StatusNote(said.orEmpty(), Modifier.zuneItem(1)) }
                    item(key = "go") {
                        Spacer(Modifier.height(zuneUnits(8f)))
                        ZuneWideButton(ZuneIcon.Install, if (busy) "reading…" else "choose the file", Modifier.zuneItem(2), enabled = !busy) {
                            pick.launch(arrayOf(ANY_TYPE))
                        }
                    }
                }
                is ImportStep.Locked -> {
                    item(key = "about") { FormNote("type the passphrase the file was sealed with.", Modifier.zuneItem(0)) }
                    item(key = "typed") {
                        ZuneTextBox(typed, { typed = it; said = null }, "passphrase", Modifier.zuneItem(1), kind = EntryKind.Secret)
                    }
                    item(key = "status") { StatusNote(said.orEmpty(), Modifier.zuneItem(2)) }
                    item(key = "go") {
                        Spacer(Modifier.height(zuneUnits(8f)))
                        ZuneWideButton(ZuneIcon.Open, if (busy) "opening…" else "open", Modifier.zuneItem(3), enabled = !busy && typed.isNotEmpty()) {
                            busy = true
                            said = null
                            val passphrase = typed.toCharArray()
                            scope.launch {
                                // Opened and summed up together off the main thread, as the
                                // summary reads the settings through again, and still busy until
                                // both are done. A file that makes either fail in any way, even by
                                // asking for more memory than the phone gives, is damaged: one
                                // line, not a crash.
                                val (restore, preview) = try {
                                    withContext(Dispatchers.Default) {
                                        val opened = app.backup.open(now.file, passphrase)
                                        opened to (opened as? Restore.Ready)?.let { preview(it.snapshot) }
                                    }
                                } catch (e: CancellationException) {
                                    // The page was left: there is nothing to say.
                                    throw e
                                } catch (e: Throwable) {
                                    Restore.WrongOrDamaged to null
                                } finally {
                                    passphrase.fill('\u0000')
                                }
                                busy = false
                                when (restore) {
                                    // Always summed up when ready; were it not, the page still says so.
                                    is Restore.Ready -> if (preview != null) {
                                        typed = ""
                                        step = preview
                                    } else {
                                        said = NotOpened
                                    }
                                    Restore.WrongOrDamaged -> said = NotOpened
                                    Restore.Newer -> said = "this file is from a newer version of the launcher: update this one first. nothing was changed"
                                    Restore.NotSettings -> said = "this is not a settings file: nothing was changed"
                                }
                            }
                        }
                    }
                    item(key = "other") {
                        SettingRow("choose another file", Modifier.zuneItem(4), blocked = if (busy) "waits for the file to open" else null) {
                            typed = ""
                            said = null
                            step = ImportStep.Pick
                        }
                    }
                }
                is ImportStep.Open -> confirm(now, busy, said) {
                    busy = true
                    said = null
                    // Finished even if the page goes meanwhile: an import kept but not restarted
                    // into would otherwise wait for whenever the launcher next starts.
                    scope.launch(NonCancellable) {
                        val kept = withContext(Dispatchers.IO) { runCatching { app.backup.stage(now.snapshot) }.isSuccess }
                        if (!kept) {
                            busy = false
                            said = "this phone could not store the sign-ins safely: nothing was changed"
                            return@launch
                        }
                        app.playback.pause()
                        restartLauncher(context.applicationContext)
                    }
                }
            }
        }
    }
}

/** The confirm step for [snapshot]: its counts by area, and which of the extra lines it needs. */
private fun preview(snapshot: Snapshot) = ImportStep.Open(
    snapshot,
    BackupSummary.of(snapshot),
    ownFonts = BackupSummary.ownFonts(snapshot),
    shortcuts = BackupSummary.shortcuts(snapshot) > 0,
)

/**
 * The confirm step: what the file holds, what replacing means, and the one button that does it.
 * The counts are a list of short sentences that wrap, so they take the paragraph type, dimmed,
 * like every other line on a form page, and the note on replacing stays the one line at full
 * strength above the button.
 */
private fun LazyListScope.confirm(open: ImportStep.Open, busy: Boolean, said: String?, replace: () -> Unit) {
    item(key = "about") { FormNote("the file holds:", Modifier.zuneItem(0)) }
    itemsIndexed(open.lines, key = { index, _ -> "line$index" }) { index, line ->
        SettingHint(line, Modifier.zuneItem(1 + index), top = 4f)
    }
    val after = 1 + open.lines.size
    item(key = "replace") {
        Spacer(Modifier.height(zuneUnits(8f)))
        FormNote(
            listOfNotNull(
                "importing replaces everything set up on this phone with the file's settings: nothing is merged, and what is here now is gone.",
                FontsLeftOut.takeIf { open.ownFonts },
                ShortcutsPinnedAgain.takeIf { open.shortcuts },
                "the launcher restarts to finish.",
            ).joinToString(" "),
            Modifier.zuneItem(after),
        )
    }
    item(key = "status") { StatusNote(said.orEmpty(), Modifier.zuneItem(after + 1)) }
    item(key = "go") {
        Spacer(Modifier.height(zuneUnits(8f)))
        ZuneWideButton(ZuneIcon.Install, if (busy) "replacing…" else "replace and restart", Modifier.zuneItem(after + 2), enabled = !busy, onClick = replace)
    }
}

// Said when a file does not open: a wrong passphrase and a damaged file cannot be told apart.
private const val NotOpened = "wrong passphrase, or the file is damaged: nothing was changed"

// Said before an import and after it, when the file has the owner's fonts chosen or holds shortcuts.
private const val FontsLeftOut = "your font files are not in the file: pick them again on the typeface page. until then selawik is in use."
private const val ShortcutsPinnedAgain = "a shortcut an app pinned to home itself, such as a web page or a contact, has to be pinned again from that app."

/** A form note whose changes are read out, so a screen reader hears each result as it comes. */
@Composable
private fun StatusNote(text: String, modifier: Modifier = Modifier) {
    FormNote(text, modifier.semantics { liveRegion = LiveRegionMode.Polite })
}

/** A form's scrolling list, clear of the keyboard, starting where every settings page does. */
@Composable
private fun FormList(content: LazyListScope.() -> Unit) {
    val list = rememberLazyListState()
    LazyColumn(
        Modifier.fillMaxSize().imePadding().scrollBar(list),
        list,
        contentPadding = PaddingValues(top = zuneUnits(SettingsLead), bottom = listFoot() + zuneUnits(SettingsTail)),
        content = content,
    )
}

// What the file is offered as, and what the picker shows: any file, as a phone's file manager
// may have given a copied export any type.
private const val FILE_TYPE = "application/octet-stream"
private const val ANY_TYPE = "*/*"
