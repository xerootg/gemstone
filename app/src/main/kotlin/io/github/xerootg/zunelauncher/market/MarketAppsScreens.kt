package io.github.xerootg.zunelauncher.market

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.Role
import io.github.xerootg.zunelauncher.Screen
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.media.CatalogueStatus
import io.github.xerootg.zunelauncher.media.MarketApp
import io.github.xerootg.zunelauncher.media.MarketAppList
import io.github.xerootg.zunelauncher.media.MarketProvider
import io.github.xerootg.zunelauncher.media.MarketResult
import io.github.xerootg.zunelauncher.media.MarketTrouble
import io.github.xerootg.zunelauncher.media.ShelfPart
import io.github.xerootg.zunelauncher.media.marketCall
import io.github.xerootg.zunelauncher.motion.HeroOrigin
import io.github.xerootg.zunelauncher.motion.HoldTiming
import io.github.xerootg.zunelauncher.motion.LocalEntryKeep
import io.github.xerootg.zunelauncher.motion.zuneContent
import io.github.xerootg.zunelauncher.motion.zunePress
import io.github.xerootg.zunelauncher.music.EmptyLine
import io.github.xerootg.zunelauncher.music.ListGap
import io.github.xerootg.zunelauncher.music.LoadingLine
import io.github.xerootg.zunelauncher.music.PictureRow
import io.github.xerootg.zunelauncher.music.rememberPlace
import io.github.xerootg.zunelauncher.ui.LocalPalette
import io.github.xerootg.zunelauncher.ui.ZunePivot
import io.github.xerootg.zunelauncher.ui.ZuneScreen
import io.github.xerootg.zunelauncher.ui.StripTop
import io.github.xerootg.zunelauncher.ui.zuneUnits
import io.github.xerootg.zunelauncher.ui.rememberPullDown
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

internal const val NoAppCatalogue = "no app catalogue is set up"

/** The section after the named lists, listing each catalogue's categories. */
private const val Categories = "categories"

/** The last section, after the categories: the apps on the phone the catalogues have newer versions of. */
private const val Updates = "updates"

/** Each app catalogue's named lists, or why it could not give them. */
private class Lists(val provider: MarketProvider, val lists: List<MarketAppList>, val trouble: MarketTrouble?)

/**
 * The apps section: a twist of the named lists the app catalogues keep, each list a section of
 * its own, then their categories, then the updates for apps on the phone. A list that two catalogues both keep shows them one after
 * another under their names. A catalogue whose lists could not be read says why over every
 * section, and so does one whose own copy is being read or failed to read; tapping that line
 * reads it again. Opening the section brings each catalogue's copy up to date when it is old,
 * and pulling a list down past its top does so whatever its age.
 */
@Composable
fun MarketAppsScreen(app: ZuneApp, open: (Screen, HeroOrigin?) -> Unit) {
    val withApps = rememberProviders(app).filter { it.apps != null }
    val ready = rememberSourcesReady(app)
    val revision = rememberAppsRevision(withApps)
    LaunchedEffect(withApps) { withApps.forEach { it.apps?.freshen(force = false) } }
    // Kept with the page, as its shelves are, so it comes back from an app's page as it was.
    val keep = LocalEntryKeep.current
    // Asking again counts up here, kept with the page too, so a retry reads every catalogue afresh.
    val attempts = keep.keep("lists-attempts", emptyList()) { MutableStateFlow(0) }
    val attempt by attempts.collectAsState()
    // The lists last read stay shown while they are read again, so the twist never leaves the
    // screen and keeps its section and scroll. Their names do not hang on the catalogues' copies
    // (the shelves under them are read again when those change), so a new copy does not reread them.
    val shown = keep.keep("lists-shown", emptyList()) { MutableStateFlow<List<Lists>?>(null) }
    keep.keep("lists", listOf(withApps, attempt)) {
        launch { shown.value = withApps.map { provider -> listsOf(provider) } }
    }
    val all = shown.collectAsState().value
    val recovery = rememberRecovery(app, open)
    val retry: () -> Unit = {
        recovery.retry()
        attempts.value++
    }
    val pull = rememberPullDown { withApps.forEach { it.apps?.freshen(force = true) } }
    Box(Modifier.fillMaxSize()) {
        MarketBackdrop(rememberBackdropPicture(rememberProviders(app)))
        // The lists hold still as an app's page arrives.
        ZuneScreen("apps", contentTop = StripTop, contentMotion = { zuneContent(0f, stillLeavingForward = { true }) }) {
            when {
                withApps.isEmpty() -> StripPageLine { if (ready) EmptyLine(NoAppCatalogue) else LoadingLine() }
                all == null -> StripPageLine { LoadingLine() }
                else -> HoldTiming {
                    val names = all.flatMap { it.lists.map(MarketAppList::name) }.distinct() + Categories + Updates
                    ZunePivot(names, stripMoves = ChartStripMoves) { page ->
                        Column(Modifier.fillMaxSize().nestedScroll(pull)) {
                            CatalogueLines(withApps)
                            TroubleLines(all, retry, recovery.signIn)
                            if (names[page] == Categories) {
                                CategoryList(app, withApps, revision, open)
                            } else if (names[page] == Updates) {
                                UpdatesList(withApps, open)
                            } else {
                                AppList(app, all, names[page], revision, open)
                            }
                        }
                    }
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

/**
 * Every app catalogue's revision together, which changes whenever any of their copies does, so a
 * page keyed on it reads its lists again.
 */
@Composable
internal fun rememberAppsRevision(providers: List<MarketProvider>): List<Int> {
    val revisions = remember(providers) {
        val flows = providers.mapNotNull { it.apps?.revision }
        if (flows.isEmpty()) flowOf(emptyList()) else combine(flows) { it.toList() }
    }
    return revisions.collectAsState(providers.map { it.apps?.revision?.value ?: 0 }).value
}

/**
 * One line for each app catalogue with something to say about its own copy, after its name: how
 * far a read has got, or why the last one failed, which a tap tries again.
 */
@Composable
internal fun CatalogueLines(providers: List<MarketProvider>) {
    val palette = LocalPalette.current
    val notes = remember(providers) {
        val flows = providers.mapNotNull { provider -> provider.apps?.status?.map { provider to it } }
        if (flows.isEmpty()) flowOf(emptyList()) else combine(flows) { it.toList() }
    }.collectAsState(emptyList<Pair<MarketProvider, CatalogueStatus?>>()).value
    for ((provider, note) in notes) {
        if (note == null) continue
        val tap = if (note.failed) Modifier.zunePress(highlight = palette.text, role = Role.Button) { provider.apps?.freshen(force = true) } else Modifier
        val line = "${provider.name}: ${note.line}"
        EmptyLine(line, tap.spokenAsStage(line))
    }
}

/** Each catalogue whose lists could not be read, by name, and why; tapping one asks every catalogue again. */
@Composable
private fun TroubleLines(all: List<Lists>, retry: () -> Unit, signIn: (() -> Unit)?) {
    for (lists in all) lists.trouble?.let { TroubleLine(it, retry, signIn, label = lists.provider.name) }
}

/** The apps on the list named [name], from every catalogue that keeps one of that name. */
@Composable
private fun AppList(app: ZuneApp, all: List<Lists>, name: String, revision: List<Int>, open: (Screen, HeroOrigin?) -> Unit) {
    val keeping = all.filter { lists -> lists.lists.any { it.name == name } }
    val shelf = rememberShelf("list-$name", keeping.map(Lists::provider), copy = revision) { provider, page ->
        val list = keeping.firstOrNull { it.provider.id == provider.id }?.lists?.firstOrNull { it.name == name }
        list?.let { provider.apps?.apps(it, page) }
    }
    val recovery = rememberRecovery(app, open)
    Listing {
        shelfParts(shelf, empty = "no apps on this list", none = NoAppCatalogue, recovery = recovery, pullable = true) { part -> appRows(part, open) }
    }
}

/** Every catalogue's categories under its name; each opens a page of its apps. */
@Composable
private fun CategoryList(app: ZuneApp, providers: List<MarketProvider>, revision: List<Int>, open: (Screen, HeroOrigin?) -> Unit) {
    val shelf = rememberShelf(Categories, providers, copy = revision) { provider, page -> provider.apps?.categories(page) }
    val recovery = rememberRecovery(app, open)
    Listing {
        shelfParts(shelf, empty = "no categories", none = NoAppCatalogue, recovery = recovery, pullable = true) { part ->
            items(part.items) { list ->
                val place = rememberPlace()
                NameRow(list.name, place) {
                    open(Screen.MarketAppCategory(part.provider.id, list), HeroOrigin("market-list-${part.provider.id}-${list.key}", place.rect))
                }
            }
        }
    }
}

/**
 * One category's apps, by name, from the catalogue that keeps it: a plain list page under the
 * category's name, which can be pulled down to bring the catalogue up to date.
 */
@Composable
fun MarketAppCategoryPage(app: ZuneApp, providerId: String, list: MarketAppList, open: (Screen, HeroOrigin?) -> Unit) {
    val provider = rememberProvider(app, providerId)
    val ready = rememberSourcesReady(app)
    val providers = listOfNotNull(provider)
    val revision = rememberAppsRevision(providers)
    val shelf = rememberShelf("category", providers, list, copy = revision) { it, page -> it.apps?.apps(list, page) }
    val recovery = rememberRecovery(app, open)
    val pull = rememberPullDown { provider?.apps?.freshen(force = true) }
    Box(Modifier.fillMaxSize()) {
        MarketBackdrop(rememberBackdropPicture(rememberProviders(app)))
        ZuneScreen(list.name.lowercase(), contentMotion = { zuneContent(65f, stillLeavingForward = { true }) }) {
            // A plain list page: its content already starts at the list's top.
            if (provider == null) return@ZuneScreen if (ready) EmptyLine(NoLongerSetUp, Modifier.padding(top = zuneUnits(ListGap))) else LoadingLine(Modifier.padding(top = zuneUnits(ListGap)))
            Column(Modifier.fillMaxSize().nestedScroll(pull)) {
                CatalogueLines(providers)
                HoldTiming {
                    Listing {
                        shelfParts(shelf, empty = "no apps in this category", none = NoAppCatalogue, recovery = recovery, pullable = true) { part -> appRows(part, open) }
                    }
                }
            }
        }
    }
}

/** A part's apps as rows of icon, name and publisher, each opening the app's page. */
internal fun LazyListScope.appRows(part: ShelfPart<MarketApp>, open: (Screen, HeroOrigin?) -> Unit) {
    items(part.items) { entry ->
        val title = rememberPlace()
        val icon = rememberPlace()
        PictureRow(entry.name, entry.publisher, entry.icon, Modifier, title, icon) {
            open(Screen.MarketAppPage(part.provider.id, entry), HeroOrigin("market-app-${part.provider.id}-${entry.key}", title.rect, icon.rect))
        }
    }
}
