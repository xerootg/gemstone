package io.github.xerootg.zunelauncher.market

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import io.github.xerootg.zunelauncher.Screen
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.motion.Away
import io.github.xerootg.zunelauncher.motion.HeroOrigin
import io.github.xerootg.zunelauncher.motion.LocalTransition
import io.github.xerootg.zunelauncher.motion.Move
import io.github.xerootg.zunelauncher.motion.Moves
import io.github.xerootg.zunelauncher.motion.Phase
import io.github.xerootg.zunelauncher.motion.zuneMotion
import io.github.xerootg.zunelauncher.music.RowText
import io.github.xerootg.zunelauncher.ui.EntryKind
import io.github.xerootg.zunelauncher.ui.LocalPalette
import io.github.xerootg.zunelauncher.ui.ZuneScreen
import io.github.xerootg.zunelauncher.ui.ZuneTextBox
import io.github.xerootg.zunelauncher.ui.ZuneType
import io.github.xerootg.zunelauncher.ui.rootRect
import io.github.xerootg.zunelauncher.ui.zuneUnits

/** Where the entries start, in units down the screen: they fill its lower half. */
private const val EntriesTop = 240f

/** What makes the apps entry usable, while no catalogue offers apps. */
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
 * The marketplace's front page: music, apps and a box to search in, in the lower half of the
 * screen over the store's backdrop. Apps stays in its place, greyed with a line saying why, until
 * some catalogue offers apps. Nothing is bought here, so there is no cart.
 */
@Composable
fun MarketScreen(app: ZuneApp, open: (Screen, HeroOrigin?) -> Unit) {
    val providers = rememberProviders(app)
    val withApps = providers.any { it.apps != null }
    var query by rememberSaveable { mutableStateOf("") }
    var searchBox by remember { mutableStateOf<Rect?>(null) }
    Box(Modifier.fillMaxSize()) {
        MarketBackdrop(rememberBackdropPicture(providers))
        ZuneScreen("marketplace", contentTop = EntriesTop, contentMotion = { zuneMotion(EntryMoves) }) {
            Entry("music", "market-music") { open(Screen.MarketMusic, it) }
            Entry("apps", "market-apps", blocked = NoApps.takeUnless { withApps }) { open(Screen.MarketApps, it) }
            Box(Modifier.fillMaxWidth().height(zuneUnits(48f)).onGloballyPositioned { searchBox = it.rootRect() }, contentAlignment = Alignment.CenterStart) {
                ZuneTextBox(
                    value = query,
                    onValueChange = { query = it },
                    prompt = "search",
                    kind = EntryKind.Search,
                    onSearch = {
                        val words = query.trim()
                        if (words.isNotEmpty()) open(Screen.MarketSearch(words), HeroOrigin("market-search", searchBox))
                    },
                )
            }
        }
    }
}

/**
 * One word, 64 units tall, that glows while pressed and grows into the page it opens. One that
 * cannot be used is greyed, with [blocked] under it saying why.
 */
@Composable
private fun Entry(word: String, key: String, blocked: String? = null, onOpen: (HeroOrigin) -> Unit) {
    val palette = LocalPalette.current
    val transition = LocalTransition.current
    var bounds by remember { mutableStateOf<Rect?>(null) }
    Column(Modifier.fillMaxWidth().height(zuneUnits(64f)).padding(start = zuneUnits(12f))) {
        PressText(
            word,
            ZuneType.StoreWord,
            if (blocked == null) palette.text else palette.faint,
            Modifier
                .onGloballyPositioned { bounds = it.rootRect() }
                // The flying header stands in for this word while it grows into the next page.
                .graphicsLayer { alpha = if (transition.phase != Phase.Idle && transition.hiddenHeroKey == key) 0f else 1f },
            onClick = if (blocked == null) ({ onOpen(HeroOrigin(key, bounds)) }) else null,
        )
        if (blocked != null) RowText(blocked, ZuneType.Sub, palette.text.copy(alpha = 0.6f))
    }
}
