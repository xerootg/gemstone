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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import io.github.xerootg.zunelauncher.ZuneApp
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.ui.Alignment
import io.github.xerootg.zunelauncher.data.AppEntry
import io.github.xerootg.zunelauncher.data.NotificationService
import io.github.xerootg.zunelauncher.ui.AlphabetScrubber
import io.github.xerootg.zunelauncher.ui.IndexLetters
import io.github.xerootg.zunelauncher.ui.groupLetter
import io.github.xerootg.zunelauncher.motion.rememberArrival
import io.github.xerootg.zunelauncher.motion.zuneItem
import io.github.xerootg.zunelauncher.motion.zunePress
import io.github.xerootg.zunelauncher.ui.LetterTile
import io.github.xerootg.zunelauncher.ui.LocalPalette
import io.github.xerootg.zunelauncher.ui.ScrimOvershoot
import io.github.xerootg.zunelauncher.ui.ZuneScreen
import io.github.xerootg.zunelauncher.ui.ZuneText
import io.github.xerootg.zunelauncher.ui.ZuneType
import io.github.xerootg.zunelauncher.ui.zuneUnits
import io.github.xerootg.zunelauncher.motion.Settle
import androidx.compose.ui.graphics.graphicsLayer

private sealed interface AppRow {
    val key: String

    class Header(val letter: String) : AppRow {
        override val key get() = "header:$letter"
    }

    class App(val entry: AppEntry) : AppRow {
        override val key get() = entry.key
    }
}

@Composable
fun AppsScreen(app: ZuneApp) {
    val apps by app.apps.apps.collectAsState()
    val notes by NotificationService.notes.collectAsState()
    val palette = LocalPalette.current
    val focus = LocalFocusManager.current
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
        // The search box sits in the title slot over the header; the list starts below it.
        ZuneScreen("apps", titleSlot = {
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
                        // Drawn over the header's strokes, so it takes the secondary text colour to stay readable.
                        if (query.isEmpty()) ZuneText("search", ZuneType.Item, color = palette.dim)
                        field()
                    }
                },
            )
        }) {
            val present = remember(rows) { rows.filterIsInstance<AppRow.Header>().map { it.letter }.toSet() }
            fun jumpTo(letter: String) {
                val target = rows.indexOfFirst { it is AppRow.Header && it.letter == letter }
                if (target >= 0) listState.requestScrollToItem(target)
            }
            Box(Modifier.fillMaxSize().imePadding()) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().padding(end = 36.dp),
                    contentPadding = WindowInsets.navigationBars.asPaddingValues(),
                ) {
                    itemsIndexed(rows, key = { _, row -> row.key }) { index, row ->
                        val slot = Modifier.zuneItem { index - listState.firstVisibleItemIndex + 1 }
                        when (row) {
                            is AppRow.Header -> LetterTile(
                                row.letter,
                                slot.padding(start = zuneUnits(8f), top = 14.dp, bottom = 6.dp).zunePress { jumping = true },
                            )
                            is AppRow.App -> AppListRow(app, row.entry, notes[row.entry.owner], slot)
                        }
                    }
                }
                if (present.isNotEmpty()) {
                    AlphabetScrubber(
                        present,
                        Modifier.align(Alignment.CenterEnd).navigationBarsPadding(),
                        onLetter = ::jumpTo,
                    )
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
                    if (target >= 0) listState.requestScrollToItem(target)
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
            .graphicsLayer {
                alpha = Settle.Hard.transform(arrival())
                scaleX = ScrimOvershoot
                scaleY = ScrimOvershoot
            }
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
        IndexLetters.chunked(4).forEach { letters ->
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
