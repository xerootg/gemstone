package io.github.xerootg.zunelauncher.automation

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import io.github.xerootg.zunelauncher.Screen
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.automation.webhooks.WebHook
import io.github.xerootg.zunelauncher.automation.webhooks.WebHookStore
import io.github.xerootg.zunelauncher.automation.webhooks.formProblem
import io.github.xerootg.zunelauncher.automation.webhooks.hookIsPlain
import io.github.xerootg.zunelauncher.automation.webhooks.shownAddress
import io.github.xerootg.zunelauncher.automation.webhooks.webHookActionId
import io.github.xerootg.zunelauncher.motion.LocalBack
import io.github.xerootg.zunelauncher.motion.zuneItem
import io.github.xerootg.zunelauncher.music.EmptyLine
import io.github.xerootg.zunelauncher.music.LoadingLine
import io.github.xerootg.zunelauncher.settings.FormNote
import io.github.xerootg.zunelauncher.settings.SettingHint
import io.github.xerootg.zunelauncher.settings.SettingRow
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

/**
 * The owner's web hooks in their order, ready to use. A tap sends a plain hook, or opens the
 * confirmation for a guarded one; the row then says how it went. Each shows its address with
 * everything after the host hidden. Holding one offers pin to home and its form in settings.
 */
@Composable
fun WebHookSection(app: ZuneApp, focus: String?, open: (Screen) -> Unit, onConfirm: (Confirmation) -> Unit) {
    val hooks = app.automation.hooks.hooks.collectAsState().value ?: return LoadingLine()
    val unreadable by app.automation.hooks.unreadable.collectAsState()
    // Only for the moment the section takes to go: what to do about it is in settings.
    if (unreadable) return EmptyLine(WebHookStore.UNREADABLE)
    val focused = hooks.indexOfFirst { webHookActionId(it.id) == focus }
    val state = rememberLazyListState(initialFirstVisibleItemIndex = focused.coerceAtLeast(0))
    LazyColumn(Modifier.fillMaxSize(), state, contentPadding = WindowInsets.navigationBars.asPaddingValues()) {
        itemsIndexed(hooks, key = { _, it -> it.id }) { index, hook ->
            val action = hook.action
            val menu = listOf(pinEntry(app, action), settingsEntry(open, Screen.WebHookForm(hook.id)))
            ActionRow(app, action, Modifier.zuneItem(index), hookLine(hook), menu, onConfirm)
        }
    }
}

/** A hook's line: its address with everything after the host hidden, and whether it is guarded. */
private fun hookLine(hook: WebHook) = shownAddress(hook.address) + if (hook.guarded) " · guarded" else ""

/**
 * The web hooks in settings, automation: each in the owner's order, a tap opening its form (where
 * plain or guarded is chosen too), holding one offering move and remove; then a row to add one.
 */
@Composable
fun WebHookSettings(app: ZuneApp, open: (Screen) -> Unit) {
    val hooks = app.automation.hooks.hooks.collectAsState().value
    val unreadable by app.automation.hooks.unreadable.collectAsState()
    val overlay = LocalOverlay.current
    when {
        hooks == null -> SettingHint("reading the saved web hooks…", top = 4f)
        unreadable -> UnreadableHooks(app)
        else -> {
            hooks.forEachIndexed { index, hook ->
                val menu = moveEntries(index, hooks.size) { by -> app.automation.change { move(hook.id, by) } } +
                    // Asked once more, since a removed hook's address and headers cannot be had back.
                    MenuAction("remove") {
                        overlay.show("remove ${hook.name}?", listOf(MenuAction("remove it: its address, headers and body are lost") { app.automation.remove(hook.id) }))
                    }
                key(hook.id) {
                    SettingRow(hook.name, detail = shownAddress(hook.address) + if (hook.guarded) " · guarded" else " · plain", onLongClick = { overlay.show(hook.name, menu) }, holdLabel = "move or remove") {
                        open(Screen.WebHookForm(hook.id))
                    }
                }
            }
            SettingRow("add a web hook", detail = "a request to an address of your own, sent when you tap it") { open(Screen.WebHookForm(null)) }
        }
    }
}

/**
 * The web hooks in settings while the saved list cannot be read: one line saying so, the add row
 * greyed, and rows to read it again or, only on the owner's word, to start a new list in its
 * place. Nothing is written over the saved list before that.
 */
@Composable
private fun UnreadableHooks(app: ZuneApp) {
    val overlay = LocalOverlay.current
    SettingHint(WebHookStore.UNREADABLE, top = 4f)
    SettingRow("add a web hook", blocked = "not until the saved ones are read again or dropped") {}
    SettingRow("read them again") { app.automation.change { reload() } }
    SettingRow("start a new list") {
        overlay.show("start a new list?", listOf(MenuAction("start over: the saved web hooks are lost") { app.automation.change { startOver() } }))
    }
}

/**
 * Adding a web hook when [id] is null, otherwise changing the saved one: a name, the address, GET
 * or POST, a body for POST, extra headers one per line, and whether it is guarded. Saved only
 * sealed, off the main thread with the save button waiting meanwhile; what is typed lives only
 * in this page's memory until then. The body and headers are typed literally: nothing is
 * capitalised, corrected or offered to the keyboard's learning.
 */
@Composable
fun WebHookFormScreen(app: ZuneApp, id: String?) {
    val existing = remember(id) { app.automation.hooks.hooks.value?.firstOrNull { it.id == id } }
    val back = LocalBack.current
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    var address by remember { mutableStateOf(existing?.address.orEmpty()) }
    var post by remember { mutableStateOf(existing?.method == WebHook.POST) }
    var body by remember { mutableStateOf(existing?.body.orEmpty()) }
    var headers by remember { mutableStateOf(existing?.headers.orEmpty()) }
    var guarded by remember { mutableStateOf(existing?.guarded ?: false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val missing = formProblem(name, address, headers)

    ZuneScreen(existing?.name ?: "add a web hook") {
        LazyColumn(Modifier.fillMaxSize().imePadding(), contentPadding = WindowInsets.navigationBars.asPaddingValues()) {
            item(key = "about") {
                FormNote("sent once each time you fire it, exactly as written here; kept sealed on this phone", Modifier.zuneItem(0))
            }
            item(key = "name") {
                ZuneTextBox(name, { name = it; problem = null }, "name", Modifier.zuneItem(1), kind = EntryKind.Line)
            }
            item(key = "gap") { Spacer(Modifier.height(zuneUnits(8f))) }
            item(key = "address") {
                ZuneTextBox(address, { address = it; problem = null }, "address, http:// or https://", Modifier.zuneItem(2), kind = EntryKind.Address)
            }
            item(key = "plain") {
                // Always present, so the boxes below do not jump as the address is typed.
                FormNote(if (hookIsPlain(address)) "not https: the request, headers and body cross the network unencrypted" else "", Modifier.zuneItem(3))
            }
            item(key = "method") {
                ZuneRow(
                    if (post) "post" else "get",
                    Modifier.zuneItem(4),
                    detail = if (post) "sends the body below; tap for get" else "sends no body; tap for post",
                ) { post = !post }
            }
            item(key = "body") {
                ZuneTextBox(body, { body = it; problem = null }, "body", Modifier.zuneItem(5), minLines = 3, kind = EntryKind.Literal)
            }
            item(key = "bodyNote") {
                FormNote(if (post) "json is sent as json, anything else as plain text, unless a header says otherwise" else "a get sends no body: this is kept, but sent only with post", Modifier.zuneItem(6))
            }
            item(key = "headers") {
                ZuneTextBox(headers, { headers = it; problem = null }, "extra headers, one per line: name: value", Modifier.zuneItem(7), minLines = 2, kind = EntryKind.Literal)
            }
            item(key = "risk") {
                ZuneRow(
                    if (guarded) "guarded" else "plain",
                    Modifier.zuneItem(8),
                    detail = if (guarded) "fires only after a confirmation and a hold" else "fires on one tap",
                ) { guarded = !guarded }
            }
            item(key = "riskNote") {
                FormNote("tap to change; guarded is for anything that should not fire by accident", Modifier.zuneItem(9))
            }
            item(key = "status") {
                FormNote(problem ?: missing.orEmpty(), Modifier.zuneItem(10))
            }
            item(key = "go") {
                Spacer(Modifier.height(zuneUnits(8f)))
                ZuneWideButton(ZuneIcon.Add, if (saving) "saving…" else "save", Modifier.zuneItem(11), enabled = missing == null && !saving) {
                    val hook = WebHook(
                        id = existing?.id.orEmpty(),
                        name = name.trim(),
                        address = address.trim(),
                        method = if (post) WebHook.POST else WebHook.GET,
                        body = body,
                        headers = headers,
                        guarded = guarded,
                    )
                    saving = true
                    scope.launch {
                        if (app.automation.save(hook, adding = existing == null)) back() else problem = CANNOT_SEAL
                        saving = false
                    }
                }
            }
        }
    }
}

const val CANNOT_SEAL = "this phone could not store it safely: try again"
