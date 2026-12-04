package io.github.xerootg.zunelauncher.apps

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.data.AppEntry
import io.github.xerootg.zunelauncher.data.Pin
import io.github.xerootg.zunelauncher.motion.rememberArrival
import io.github.xerootg.zunelauncher.motion.zuneItem
import io.github.xerootg.zunelauncher.motion.zunePress
import io.github.xerootg.zunelauncher.ui.LetterTile
import io.github.xerootg.zunelauncher.ui.LocalOverlay
import io.github.xerootg.zunelauncher.ui.LocalPalette
import io.github.xerootg.zunelauncher.ui.MenuAction
import io.github.xerootg.zunelauncher.ui.OverlayState
import io.github.xerootg.zunelauncher.ui.ZuneRow
import io.github.xerootg.zunelauncher.ui.ZuneScreen
import io.github.xerootg.zunelauncher.ui.ZuneText
import io.github.xerootg.zunelauncher.ui.ZuneType
import io.github.xerootg.zunelauncher.ui.zuneUnits
import io.github.xerootg.zunelauncher.motion.Settle
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.launch

/** The letter a name files under; everything that is not a letter goes under '#'. */
fun groupLetter(name: String): String {
    val first = name.trim().firstOrNull() ?: return "#"
    return if (first.isLetter()) first.uppercaseChar().toString() else "#"
}

const val JumpLetters = "#ABCDEFGHIJKLMNOPQRSTUVWXYZ"

private sealed interface AppRow {
    val key: String

    class Header(val letter: String) : AppRow {
        override val key get() = "header:$letter"
    }

    class App(val entry: AppEntry) : AppRow {
        override val key get() = entry.key
    }
}

fun appActions(app: ZuneApp, overlay: OverlayState, entry: AppEntry) {
    val pin = Pin.App(entry.key)
    overlay.show(
        entry.label,
        listOf(
            MenuAction(if (app.prefs.isPinned(pin)) "unpin from home" else "pin to home") { app.prefs.togglePin(pin) },
            MenuAction("app info") { app.apps.openInfo(entry) },
            MenuAction("uninstall") { app.apps.uninstall(entry) },
        ),
    )
}

fun launchApp(app: ZuneApp, entry: AppEntry) {
    if (app.apps.launch(entry)) app.prefs.noteLaunch(entry.key)
}

@Composable
fun AppsScreen(app: ZuneApp) {
    val apps by app.apps.apps.collectAsState()
    val overlay = LocalOverlay.current
    val palette = LocalPalette.current
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    var query by rememberSaveable { mutableStateOf("") }
    var jumping by remember { mutableStateOf(false) }

    val matches = remember(apps, query) {
        if (query.isBlank()) apps else apps.filter { it.label.contains(query.trim(), ignoreCase = true) }
    }
    val rows = remember(matches, query) {
        if (query.isNotBlank()) {
            matches.map { AppRow.App(it) }
        } else {
            buildList<AppRow> {
                var letter = ""
                for (entry in matches) {
                    val next = groupLetter(entry.label)
                    if (next != letter) {
                        letter = next
                        add(AppRow.Header(next))
                    }
                    add(AppRow.App(entry))
                }
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        ZuneScreen("apps") {
            BasicTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                textStyle = ZuneType.Item.copy(color = palette.text),
                cursorBrush = SolidColor(palette.accent),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = {
                    matches.firstOrNull()?.let { launchApp(app, it) }
                    focus.clearFocus()
                    query = ""
                }),
                modifier = Modifier.fillMaxWidth().padding(horizontal = zuneUnits(8f), vertical = 8.dp),
                decorationBox = { field ->
                    Box {
                        if (query.isEmpty()) ZuneText("search", ZuneType.Item, color = palette.faint)
                        field()
                    }
                },
            )
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().imePadding(),
                contentPadding = WindowInsets.navigationBars.asPaddingValues(),
            ) {
                itemsIndexed(rows, key = { _, row -> row.key }) { index, row ->
                    val slot = Modifier.zuneItem { index - listState.firstVisibleItemIndex + 1 }
                    when (row) {
                        is AppRow.Header -> LetterTile(
                            row.letter,
                            slot.padding(start = zuneUnits(8f), top = 14.dp, bottom = 6.dp).zunePress { jumping = true },
                        )
                        is AppRow.App -> ZuneRow(
                            title = row.entry.label,
                            modifier = slot,
                            leading = if (app.prefs.showIcons) ({ AppIcon(app.apps, row.entry) }) else null,
                            onLongClick = { appActions(app, overlay, row.entry) },
                            onClick = { launchApp(app, row.entry) },
                        )
                    }
                }
            }
        }
        if (jumping) {
            BackHandler { jumping = false }
            val present = remember(rows) { rows.filterIsInstance<AppRow.Header>().map { it.letter }.toSet() }
            JumpList(
                present = present,
                onDismiss = { jumping = false },
                onPick = { letter ->
                    jumping = false
                    val target = rows.indexOfFirst { it is AppRow.Header && it.letter == letter }
                    if (target >= 0) scope.launch { listState.scrollToItem(target) }
                },
            )
        }
    }
}

/**
 * Letter picker: the list dims and a grid of letter tiles rises into place. Tapping a lit
 * letter jumps the list to that group.
 */
@Composable
fun JumpList(present: Set<String>, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val palette = LocalPalette.current
    val arrival = rememberArrival()
    val rise = zuneUnits(100f)
    val tile = zuneUnits(60f)
    val gap = zuneUnits(4f)
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = Settle.Hard.transform(arrival()) }
            .background(palette.background.copy(alpha = 0.92f))
            .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
    )
    Column(
        Modifier
            .statusBarsPadding()
            .padding(start = zuneUnits(8f), top = zuneUnits(30f))
            .graphicsLayer {
                // Holds still for the first fifth, then rises while it fades in.
                val e = Settle.Firm.transform(((arrival() - 0.2f) / 0.8f).coerceIn(0f, 1f))
                translationY = rise.toPx() * (1f - e)
                alpha = e
            },
        verticalArrangement = Arrangement.spacedBy(gap),
    ) {
        JumpLetters.chunked(4).forEach { letters ->
            Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                for (char in letters) {
                    val letter = char.toString()
                    val active = letter in present
                    LetterTile(letter, Modifier.zunePress(enabled = active) { onPick(letter) }, active = active, size = tile)
                }
            }
        }
    }
}
