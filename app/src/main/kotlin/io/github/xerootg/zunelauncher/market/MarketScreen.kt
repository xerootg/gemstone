package io.github.xerootg.zunelauncher.market

import io.github.xerootg.zunelauncher.ui.hangFrom
import io.github.xerootg.zunelauncher.ui.AllLines
import io.github.xerootg.zunelauncher.ui.scrollBar
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import io.github.xerootg.zunelauncher.Screen
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.motion.Away
import io.github.xerootg.zunelauncher.motion.HeroOrigin
import io.github.xerootg.zunelauncher.motion.LocalTransition
import io.github.xerootg.zunelauncher.motion.Move
import io.github.xerootg.zunelauncher.motion.Moves
import io.github.xerootg.zunelauncher.motion.Phase
import io.github.xerootg.zunelauncher.motion.zuneMotion
import io.github.xerootg.zunelauncher.ui.EntryKind
import io.github.xerootg.zunelauncher.ui.LocalPalette
import io.github.xerootg.zunelauncher.ui.PressText
import io.github.xerootg.zunelauncher.ui.ReasonAlpha
import io.github.xerootg.zunelauncher.ui.StripTop
import io.github.xerootg.zunelauncher.ui.ZuneScreen
import io.github.xerootg.zunelauncher.ui.restOnFoot
import io.github.xerootg.zunelauncher.ui.ZuneText
import io.github.xerootg.zunelauncher.ui.ZuneTextBox
import io.github.xerootg.zunelauncher.ui.ZuneType
import io.github.xerootg.zunelauncher.ui.rootRect
import io.github.xerootg.zunelauncher.ui.zuneUnits

/** The search entry's height, and the box's own inset from each side within it, in units. */
private const val SearchRow = 48f
private const val SearchInset = 4f

/**
 * What makes the apps entry usable, while no catalogue offers apps. F-Droid always does today, so
 * this shows only once catalogues can be switched off.
 */
private const val NoApps = "needs an app catalogue; none is set up yet"

/**
 * The entries come up from behind and below; going back they sink away. They stay put while a
 * tapped word grows into the next page's header, and coming back they wait for the return to be
 * over and are simply there.
 */
private val EntryMoves = Moves(
    enterForward = Move(Away(y = 100f, z = 300f)),
    enterBack = Move.AtEnd,
    exitBack = Move(Away(y = 60f, z = 300f)),
)

/**
 * The marketplace's front page: music, apps and a box to search in, stacked on the bottom edge
 * of the screen over the marketplace's backdrop, however tall the screen. Apps stays in its place,
 * greyed with a line saying why, until some catalogue offers apps. Nothing is bought here, so
 * there is no cart.
 */
@Composable
fun MarketScreen(app: ZuneApp, open: (Screen, HeroOrigin?) -> Unit) {
    val providers = rememberProviders(app)
    val withApps = providers.any { it.apps != null }
    var query by rememberSaveable { mutableStateOf("") }
    var searchBox by remember { mutableStateOf<Rect?>(null) }
    Box(Modifier.fillMaxSize()) {
        MarketBackdrop(rememberBackdropPicture(providers))
        // The room starts under the strip that goes back; the entries rest on its foot, so the
        // space above them is whatever is left over and never pushes them off the screen. With
        // the keyboard up they rise above it, and where even the room under the strip is too
        // short for them (a turned phone), they start at its top and scroll.
        ZuneScreen("marketplace", contentTop = StripTop, contentMotion = { zuneMotion(EntryMoves) }) {
            val scroll = rememberScrollState()
            Box(Modifier.fillMaxSize().imePadding()) {
                Column(Modifier.fillMaxWidth().restOnFoot().scrollBar(scroll).verticalScroll(scroll).navigationBarsPadding()) {
                    Entry("music", "market-music") { open(Screen.MarketMusic, it) }
                    Entry("apps", "market-apps", blocked = NoApps.takeUnless { withApps }, detail = appUpdatesLine(rememberUpdateCount(app))) { open(Screen.MarketApps, it) }
                    Box(Modifier.fillMaxWidth().height(zuneUnits(SearchRow)).onGloballyPositioned { searchBox = it.rootRect() }) {
                        // Wider than the other pages' boxes, 4 in from each side, its word larger.
                        ZuneTextBox(
                            value = query,
                            onValueChange = { query = it },
                            prompt = "search",
                            kind = EntryKind.Search,
                            inset = SearchInset,
                            style = ZuneType.StoreSearch,
                            onSearch = {
                                val words = query.trim()
                                if (words.isNotEmpty()) open(Screen.MarketSearch(words), HeroOrigin("market-search", searchBox))
                            },
                        )
                    }
                }
            }
        }
    }
}

/**
 * One word, 64 units tall, that glows while pressed and grows into the page it opens. One that
 * cannot be used is greyed, with [blocked] under it saying why, in as many lines as it takes: the
 * entry grows to hold them. [detail] is a small line under a usable word, in the same place (how
 * many updates there are). A screen reader hears the word, the line, and whether it is disabled.
 */
@Composable
private fun Entry(word: String, key: String, blocked: String? = null, detail: String? = null, onOpen: (HeroOrigin) -> Unit) {
    val palette = LocalPalette.current
    val transition = LocalTransition.current
    var bounds by remember { mutableStateOf<Rect?>(null) }
    Column(
        Modifier.fillMaxWidth().heightIn(min = zuneUnits(64f))
            .semantics(mergeDescendants = true) { if (blocked != null) disabled() }
            .padding(start = zuneUnits(12f), end = zuneUnits(8f)),
    ) {
        PressText(
            word,
            ZuneType.StoreWord,
            if (blocked == null) palette.text else palette.faint,
            // Its line box at the entry's top, placed by its baseline.
            Modifier
                .hangFrom(0f, ZuneType.StoreWord)
                .onGloballyPositioned { bounds = it.rootRect() }
                // The flying header stands in for this word while it grows into the next page.
                .graphicsLayer { alpha = if (transition.phase != Phase.Idle && transition.hiddenHeroKey == key) 0f else 1f },
            onClick = if (blocked == null) ({ onOpen(HeroOrigin(key, bounds)) }) else null,
        )
        val line = blocked ?: detail
        if (line != null) ZuneText(line, ZuneType.Sub, Modifier.padding(bottom = zuneUnits(4f)), color = palette.text.copy(alpha = ReasonAlpha), maxLines = AllLines)
    }
}
