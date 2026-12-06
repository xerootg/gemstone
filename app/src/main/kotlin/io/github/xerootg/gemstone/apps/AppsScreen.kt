package io.github.xerootg.gemstone.apps

import io.github.xerootg.gemstone.ui.scrubberWidth
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.ui.platform.LocalDensity
import io.github.xerootg.gemstone.ui.PressText
import io.github.xerootg.gemstone.ui.hangFrom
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
import io.github.xerootg.gemstone.GemApp
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.ui.Alignment
import io.github.xerootg.gemstone.data.AppEntry
import io.github.xerootg.gemstone.data.NotificationService
import io.github.xerootg.gemstone.ui.AlphabetScrubber
import io.github.xerootg.gemstone.ui.IndexLetters
import io.github.xerootg.gemstone.ui.LetterRow
import io.github.xerootg.gemstone.motion.rememberArrival
import io.github.xerootg.gemstone.motion.gemItem
import io.github.xerootg.gemstone.ui.LetterMarker
import io.github.xerootg.gemstone.ui.MarkerShape
import io.github.xerootg.gemstone.ui.LocalPalette
import io.github.xerootg.gemstone.ui.ScrimOvershoot
import io.github.xerootg.gemstone.ui.GemScreen
import io.github.xerootg.gemstone.ui.GemText
import io.github.xerootg.gemstone.ui.GemType
import io.github.xerootg.gemstone.ui.forField
import io.github.xerootg.gemstone.ui.gemUnits
import io.github.xerootg.gemstone.motion.Settle
import androidx.compose.ui.graphics.graphicsLayer

@Composable
fun AppsScreen(app: GemApp) {
    val apps by app.apps.apps.collectAsState()
    val hidden by app.prefs.hiddenApps.collectAsState()
    val notes by NotificationService.notes.collectAsState()
    val palette = LocalPalette.current
    val focus = LocalFocusManager.current
    val listState = rememberLazyListState()
    var query by rememberSaveable { mutableStateOf("") }
    var jumping by remember { mutableStateOf(false) }

    val matches = remember(apps, query, hidden) { appsFor(apps, query, hidden, AppEntry::key, AppEntry::label) }
    val list = remember(matches, query) { appRows(matches, query.isNotBlank(), AppEntry::label, AppEntry::key) }

    Box(Modifier.fillMaxSize()) {
        // The search box sits in the title slot over the header; the list starts below it.
        GemScreen("apps", titleSlot = {
            BasicTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                // The plain ramp style: a field lays its text out at the density the app provides,
                // whose sp already follow the canvas, so the correction drawn text needs is not applied.
                textStyle = GemType.Item.copy(color = palette.text).forField(),
                cursorBrush = SolidColor(palette.accent),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = {
                    matches.firstOrNull()?.let { launchApp(app, it.item) }
                    focus.clearFocus()
                    query = ""
                }),
                modifier = Modifier.fillMaxWidth().padding(horizontal = gemUnits(8f), vertical = gemUnits(5f)),
                decorationBox = { field ->
                    Box {
                        // Drawn over the header's strokes, so it takes the secondary text colour to stay readable.
                        if (query.isEmpty()) GemText("search", GemType.Item, color = palette.dim)
                        field()
                    }
                },
            )
        }) {
            fun jumpTo(letter: String) {
                val target = list.rowOf(letter)
                if (target >= 0) listState.requestScrollToItem(target)
            }
            Box(Modifier.fillMaxSize().imePadding()) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().padding(end = scrubberWidth()),
                    contentPadding = WindowInsets.navigationBars.asPaddingValues(),
                ) {
                    itemsIndexed(list.rows, key = { _, row -> row.key }) { index, row ->
                        val slot = Modifier.gemItem { index - listState.firstVisibleItemIndex + 1 }
                        when (row) {
                            is LetterRow.Header -> LetterMarker(row.letter, MarkerShape.Row, slot, onClickLabel = "choose a letter") { jumping = true }
                            is LetterRow.Item -> {
                                // A hidden app's row says so in place of its notification, so a tap opens the app.
                                val shown = row.item
                                AppListRow(app, shown.item, notes[shown.item.owner], slot, opensNotification = !shown.hidden, hidden = shown.hidden)
                            }
                        }
                    }
                }
                if (list.letters.isNotEmpty()) {
                    AlphabetScrubber(
                        list.letters,
                        Modifier.align(Alignment.CenterEnd).navigationBarsPadding(),
                        onLetter = ::jumpTo,
                    )
                }
            }
        }
        if (jumping) {
            BackHandler { jumping = false }
            JumpList(
                present = list.letters,
                onDismiss = { jumping = false },
                onPick = { letter ->
                    jumping = false
                    val target = list.rowOf(letter)
                    if (target >= 0) listState.requestScrollToItem(target)
                },
            )
        }
    }
}

// The letter picker's grid, in units: how far in from the left it starts, and the least room
// above its first row. Below a tall status bar, the grid starts that much clear of the bar instead.
private const val PickerLeft = 10f
private const val PickerTop = 24f
private const val PickerClear = 4f

// Where the word that closes the picker stands in its slot, in units.
private const val CloseLeft = 12f
private const val CloseTop = 22f

/**
 * Letter picker: the list dims and a grid of letter tiles rises into place. Tapping a lit
 * letter jumps the list to that group. The first slot holds a small word that closes it, as
 * tapping beside the tiles and the system's back do; with it the grid is seven full rows of four.
 */
@Composable
fun JumpList(present: Set<String>, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val palette = LocalPalette.current
    val arrival = rememberArrival()
    val rise = gemUnits(100f)
    val density = LocalDensity.current
    val bar = with(density) { WindowInsets.statusBars.getTop(density).toDp() }
    // A fixed place from the top of the screen, unless the status bar reaches down into it.
    val top = maxOf(gemUnits(PickerTop), bar + gemUnits(PickerClear))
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
            .padding(start = gemUnits(PickerLeft), top = top)
            .graphicsLayer {
                // Holds still for the first fifth, then rises while it fades in.
                val e = Settle.Firm.transform(((arrival() - 0.2f) / 0.8f).coerceIn(0f, 1f))
                translationY = rise.toPx() * (1f - e)
                alpha = e
            },
    ) {
        (listOf<String?>(null) + IndexLetters.map { it.toString() }).chunked(4).forEach { slots ->
            // Each tile's outline is smaller than its slot, which leaves the gaps between them.
            Row {
                for (letter in slots) {
                    if (letter == null) {
                        CloseWord(onDismiss)
                    } else {
                        LetterMarker(letter, MarkerShape.Picker, active = letter in present) { onPick(letter) }
                    }
                }
            }
        }
    }
}

/** The picker's first slot: a small word in the heaviest weight that closes it, glowing while pressed. */
@Composable
private fun CloseWord(onDismiss: () -> Unit) {
    val slot = gemUnits(MarkerShape.Picker.slotWidth)
    PressText(
        "back",
        GemType.Heading,
        LocalPalette.current.text,
        Modifier.padding(start = gemUnits(CloseLeft)).hangFrom(CloseTop, GemType.Heading),
        touch = Modifier.size(slot),
        onClick = onDismiss,
    )
}
