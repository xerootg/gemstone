package io.github.xerootg.zunelauncher.market

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import io.github.xerootg.zunelauncher.Screen
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.media.MarketApp
import io.github.xerootg.zunelauncher.media.MarketAppList
import io.github.xerootg.zunelauncher.media.MarketProvider
import io.github.xerootg.zunelauncher.media.MarketResult
import io.github.xerootg.zunelauncher.media.MarketTrouble
import io.github.xerootg.zunelauncher.media.marketCall
import io.github.xerootg.zunelauncher.motion.HeroOrigin
import io.github.xerootg.zunelauncher.motion.HoldTiming
import io.github.xerootg.zunelauncher.motion.LocalEntryKeep
import io.github.xerootg.zunelauncher.motion.zuneContent
import io.github.xerootg.zunelauncher.music.CroppedArt
import io.github.xerootg.zunelauncher.music.EmptyLine
import io.github.xerootg.zunelauncher.music.LoadingLine
import io.github.xerootg.zunelauncher.music.PictureRow
import io.github.xerootg.zunelauncher.music.rememberPlace
import io.github.xerootg.zunelauncher.ui.LocalPalette
import io.github.xerootg.zunelauncher.ui.ToolbarAction
import io.github.xerootg.zunelauncher.ui.ZuneIcon
import io.github.xerootg.zunelauncher.ui.ZunePivot
import io.github.xerootg.zunelauncher.ui.ZuneScreen
import io.github.xerootg.zunelauncher.ui.ZuneToolbar
import io.github.xerootg.zunelauncher.ui.ZuneType
import io.github.xerootg.zunelauncher.ui.zuneUnits
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val NoAppCatalogue = "no app catalogue is set up"

/** Each app catalogue's named lists, or why it could not give them. */
private class Lists(val provider: MarketProvider, val lists: List<MarketAppList>, val trouble: MarketTrouble?)

/**
 * The apps section: a twist of the named lists the app catalogues keep, each list a section of
 * its own. A list that two catalogues both keep shows them one after another under their names. A
 * catalogue whose lists could not be read says why over every section.
 */
@Composable
fun MarketAppsScreen(app: ZuneApp, open: (Screen, HeroOrigin?) -> Unit) {
    val withApps = rememberProviders(app).filter { it.apps != null }
    // Kept with the page, as its shelves are, so it comes back from an app's page as it was.
    val keep = LocalEntryKeep.current
    val read = keep.keep("lists", listOf(withApps)) {
        MutableStateFlow<List<Lists>?>(null).also { flow ->
            keep.scope.launch { flow.value = withApps.map { provider -> listsOf(provider) } }
        }
    }
    val all = read.collectAsState().value
    Box(Modifier.fillMaxSize()) {
        MarketBackdrop(null)
        // The lists hold still as an app's page arrives.
        ZuneScreen("apps", contentTop = 65f, contentMotion = { zuneContent(0f, stillLeavingForward = { true }) }) {
            val names = all?.flatMap { it.lists.map(MarketAppList::name) }?.distinct()
            when {
                withApps.isEmpty() -> EmptyLine(NoAppCatalogue)
                all == null -> LoadingLine()
                names.isNullOrEmpty() -> if (all.any { it.trouble != null }) TroubleLines(all) else EmptyLine("no lists of apps to show")
                else -> HoldTiming {
                    ZunePivot(names, stripMoves = ChartStripMoves) { page -> AppList(app, all, names[page], open) }
                }
            }
        }
    }
}

private suspend fun listsOf(provider: MarketProvider): Lists =
    when (val answer = marketCall { provider.apps?.lists() ?: MarketResult.Refused(MarketTrouble.NotOffered) }) {
        is MarketResult.Found -> Lists(provider, answer.value, null)
        is MarketResult.Refused -> Lists(provider, emptyList(), answer.trouble)
    }

/** Each catalogue whose lists could not be read, by name, and why. */
@Composable
private fun TroubleLines(all: List<Lists>) {
    Column {
        for (lists in all) lists.trouble?.let { EmptyLine("${lists.provider.name}: ${it.line}", maxLines = 2) }
    }
}

/** The apps on the list named [name], from every catalogue that keeps one of that name. */
@Composable
private fun AppList(app: ZuneApp, all: List<Lists>, name: String, open: (Screen, HeroOrigin?) -> Unit) {
    val keeping = all.filter { lists -> lists.lists.any { it.name == name } }
    val shelf = rememberShelf("list-$name", keeping.map(Lists::provider)) { provider, page ->
        val list = keeping.firstOrNull { it.provider.id == provider.id }?.lists?.firstOrNull { it.name == name }
        list?.let { provider.apps?.apps(it, page) }
    }
    Column(Modifier.fillMaxSize()) {
        TroubleLines(all)
        Listing {
            shelfParts(shelf, empty = "no apps on this list", none = NoAppCatalogue, retry = app.sources::retry) { part ->
                items(part.items) { entry ->
                    val title = rememberPlace()
                    val icon = rememberPlace()
                    PictureRow(entry.name, entry.publisher, entry.icon, Modifier, title, icon) {
                        open(Screen.MarketAppPage(part.provider.id, entry), HeroOrigin("market-app-${part.provider.id}-${entry.key}", title.rect, icon.rect))
                    }
                }
            }
        }
    }
}

/**
 * One app: a twist of its details and its screenshots, with its name under the strip and its
 * icon dim behind the page. The details start with install, which hands it to the phone's own
 * installer; if that cannot start, one line says why.
 */
@Composable
fun MarketAppPage(app: ZuneApp, providerId: String, entry: MarketApp) {
    val provider = rememberProvider(app, providerId)
    Box(Modifier.fillMaxSize()) {
        MarketBackdrop(entry.icon)
        ZuneScreen(entry.name.lowercase(), contentTop = 65f, contentRise = 0f) {
            if (provider == null) return@ZuneScreen EmptyLine("this catalogue is no longer set up")
            ZunePivot(listOf("details", "screenshots"), stripMoves = StoreStripMoves, caption = entry.name) { page ->
                if (page == 0) Details(app, provider, entry) else Screenshots(app, provider, entry)
            }
        }
    }
}

@Composable
private fun Details(app: ZuneApp, provider: MarketProvider, entry: MarketApp) {
    val palette = LocalPalette.current
    val scope = rememberCoroutineScope()
    var attempt by remember { mutableIntStateOf(0) }
    val answer = rememberAnswer(provider, entry.key, attempt) { provider.apps?.app(entry.key) }
    val details = (answer as? MarketResult.Found)?.value
    var installing by remember { mutableStateOf(false) }
    var refused by remember { mutableStateOf<MarketTrouble?>(null) }
    Listing {
        item {
            ZuneToolbar(
                listOf(
                    ToolbarAction(ZuneIcon.Install, if (details?.installed == true) "update" else "install", enabled = details != null && !installing) {
                        installing = true
                        scope.launch {
                            val result = withContext(Dispatchers.Default) { marketCall { provider.apps?.install(entry.key) ?: MarketResult.Refused(MarketTrouble.NotOffered) } }
                            refused = (result as? MarketResult.Refused)?.trouble
                            installing = false
                        }
                    },
                ),
                Modifier.padding(top = zuneUnits(16f)),
            )
        }
        // Tapping the line clears it; install asks again.
        refused?.let { trouble -> item { TroubleLine(trouble) { refused = null } } }
        when {
            answer == null -> item { LoadingLine() }
            answer is MarketResult.Refused -> item {
                TroubleLine(answer.trouble) {
                    app.sources.retry()
                    attempt++
                }
            }
        }
        if (details != null) {
            item { Box(Modifier.height(zuneUnits(20f))) }
            item { Fact("version", details.version) }
            item { Fact("publisher", details.app.publisher) }
            item {
                BasicText(
                    details.description,
                    Modifier.padding(start = zuneUnits(8f), end = zuneUnits(8f), top = zuneUnits(20f)),
                    style = ZuneType.Description.copy(color = palette.text),
                )
            }
            item {
                BasicText(
                    details.copyright,
                    Modifier.padding(start = zuneUnits(8f), end = zuneUnits(8f), top = zuneUnits(24f), bottom = zuneUnits(16f)),
                    style = ZuneType.Description.copy(color = palette.text),
                )
            }
        }
    }
}

/** A label in the heaviest face followed on the same line by its value, regular and dimmed. */
@Composable
private fun Fact(label: String, value: String) {
    val palette = LocalPalette.current
    BasicText(
        buildAnnotatedString {
            withStyle(SpanStyle(fontWeight = ZuneType.Name.fontWeight)) { append("$label ") }
            withStyle(SpanStyle(color = palette.text.copy(alpha = 0.6f))) { append(value) }
        },
        Modifier.padding(start = zuneUnits(8f), bottom = zuneUnits(4f)),
        style = ZuneType.Action.copy(color = palette.text),
        maxLines = 1,
    )
}

/** The app's screenshots two across, read a page at a time. */
@Composable
private fun Screenshots(app: ZuneApp, provider: MarketProvider, entry: MarketApp) {
    val shelf = rememberShelf("screenshots", listOf(provider), entry.key) { it, page -> it.apps?.screenshots(entry.key, page) }
    Listing {
        shelfParts(shelf, empty = "no screenshots", none = "no screenshots", retry = app.sources::retry) { part ->
            items(part.items.chunked(2)) { pair ->
                Row {
                    for (picture in pair) {
                        Box(Modifier.size(zuneUnits(136f), zuneUnits(100f)), contentAlignment = Alignment.Center) {
                            CroppedArt(picture, zuneUnits(132f), zuneUnits(96f))
                        }
                    }
                }
            }
        }
    }
}
