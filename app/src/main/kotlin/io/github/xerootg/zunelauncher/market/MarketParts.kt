package io.github.xerootg.zunelauncher.market

import androidx.compose.foundation.lazy.rememberLazyListState
import io.github.xerootg.zunelauncher.ui.scrollBar
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import io.github.xerootg.zunelauncher.Screen
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.media.MarketProvider
import io.github.xerootg.zunelauncher.media.MarketResult
import io.github.xerootg.zunelauncher.media.MarketShelf
import io.github.xerootg.zunelauncher.media.MarketTrouble
import io.github.xerootg.zunelauncher.media.PageAsk
import io.github.xerootg.zunelauncher.media.ShelfAsk
import io.github.xerootg.zunelauncher.media.ShelfPart
import io.github.xerootg.zunelauncher.media.marketCall
import io.github.xerootg.zunelauncher.media.retryable
import io.github.xerootg.zunelauncher.motion.Accel
import io.github.xerootg.zunelauncher.motion.Away
import io.github.xerootg.zunelauncher.motion.HeroOrigin
import io.github.xerootg.zunelauncher.motion.LocalEntryKeep
import io.github.xerootg.zunelauncher.motion.LocalTransition
import io.github.xerootg.zunelauncher.motion.Move
import io.github.xerootg.zunelauncher.motion.Moves
import io.github.xerootg.zunelauncher.motion.Settle
import io.github.xerootg.zunelauncher.motion.zunePress
import io.github.xerootg.zunelauncher.music.ArtistBackdrop
import io.github.xerootg.zunelauncher.music.EmptyLine
import io.github.xerootg.zunelauncher.music.ListGap
import io.github.xerootg.zunelauncher.music.ListHeading
import io.github.xerootg.zunelauncher.music.LoadingLine
import io.github.xerootg.zunelauncher.music.arrived
import io.github.xerootg.zunelauncher.ui.LocalPalette
import io.github.xerootg.zunelauncher.ui.RoundButton
import io.github.xerootg.zunelauncher.ui.RoundSpec
import io.github.xerootg.zunelauncher.ui.ZuneIcon
import io.github.xerootg.zunelauncher.ui.ListTop
import io.github.xerootg.zunelauncher.ui.RunOut
import io.github.xerootg.zunelauncher.ui.StripTop
import io.github.xerootg.zunelauncher.ui.listFoot
import io.github.xerootg.zunelauncher.ui.zuneUnits
import androidx.compose.ui.Alignment
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Why a page about something from a catalogue that has since gone shows nothing. */
internal const val NoLongerSetUp = "this catalogue is no longer set up"

// The strip leaving on back, as on every strip page: back and down a little, gone quickly.
private val StripExitBack = Move(Away(y = 10f, z = 400f), Settle(70), frames = 11)

/** The marketplace's strip pages: the strip waits, then grows in from small, right of centre and below. */
internal val StoreStripMoves = Moves(
    enterForward = Move(Away(x = 87f, y = 95f, scale = 0.2f), Settle.Standard, delay = 13, frames = 16),
    exitBack = StripExitBack,
)

/** The charts and the app list grow their strip in from a nearer start, near the left. */
internal val ChartStripMoves = Moves(
    enterForward = Move(Away(x = 27f, y = 95f, scale = 0.4f), Settle.Standard, delay = 13, frames = 16),
    exitBack = StripExitBack,
)

/** The catalogues the marketplace shows, following accounts being added and removed. */
@Composable
internal fun rememberProviders(app: ZuneApp): List<MarketProvider> = app.market.collectAsState().value

/**
 * Whether the media sources have been set up since the app started. Until then no catalogue is
 * listed yet, so a page shows its loading line rather than saying there is none.
 */
@Composable
internal fun rememberSourcesReady(app: ZuneApp): Boolean = app.sources.ready.collectAsState().value

/** The provider named [id], while it is still there. */
@Composable
internal fun rememberProvider(app: ZuneApp, id: String): MarketProvider? = rememberProviders(app).firstOrNull { it.id == id }

/** A shelf as a screen holds it: its parts, null until the first read is in, and how to read on. */
@Stable
internal class Shelf<T>(val parts: List<ShelfPart<T>>?, val more: (String) -> Unit)

/**
 * The shelf named [name] on this page, of every provider in [providers] that has it, read off the
 * main thread when it is first shown and again whenever the providers or [keys] change. It is
 * kept with the page's place on the back stack, not with its composition, so a page coming back
 * from one opened over it, or a section swiped back into view, has what it had read at once, and
 * its list can scroll back to where it was. When [copy] changes (a catalogue's copy was read
 * anew) the shelf is read again in place: what it shows stays until the new read is in, so the
 * list keeps its length, its place and the pages read on with the expand button.
 */
@Composable
internal fun <T> rememberShelf(name: String, providers: List<MarketProvider>, vararg keys: Any?, copy: Any? = null, ask: ShelfAsk<T>): Shelf<T> {
    val keep = LocalEntryKeep.current
    val held = keep.keep("shelf-$name", listOf(providers, *keys)) {
        KeptShelf(MarketShelf(providers, ask = ask), this, copy).also { kept -> launch { kept.shelf.load() } }
    }
    LaunchedEffect(held, copy) { held.readFor(copy) }
    val parts by held.shelf.parts.collectAsState()
    return remember(held, parts) { Shelf(parts) { id -> keep.scope.launch { held.shelf.more(id) } } }
}

// A kept shelf, the scope its reads run in (ended when the shelf is replaced), and the catalogue
// copy it was last read for. Only the main thread touches [readAt] and [reading].
private class KeptShelf<T>(val shelf: MarketShelf<T>, private val scope: CoroutineScope, private var readAt: Any?) {
    private var reading: Job? = null

    fun readFor(copy: Any?) {
        if (copy == readAt) return
        readAt = copy
        // A newer copy makes a re-read still out for an older one moot.
        reading?.cancel()
        reading = scope.launch { shelf.reload() }
    }
}

/**
 * One answer from one provider, asked off the main thread once per [keys]: null while asking,
 * including while asking again, so a page shows its loading line rather than the old refusal.
 * A provider without the capability answers that it does not offer it.
 */
@Composable
internal fun <T> rememberAnswer(vararg keys: Any?, ask: suspend () -> MarketResult<T>?): MarketResult<T>? =
    produceState<MarketResult<T>?>(null, *keys) {
        value = null
        value = withContext(Dispatchers.Default) { marketCall { ask() ?: MarketResult.Refused(MarketTrouble.NotOffered) } }
    }.value

/**
 * Every part of a shelf, one after another, each under its provider's name: [body] lists its
 * items, and under them comes one line, whichever fits: why the last read failed (tap to ask
 * again where that can help, or to sign in again), [empty] for a provider with nothing, the loading line while a read
 * is out, or the expand button that reads the next page. [none] stands for the whole shelf when
 * no provider has it. On a [pullable] page, each app catalogue's heading also offers a screen
 * reader what pulling the list down does: bringing the catalogue's copy up to date. A line that
 * stands for the whole shelf comes after the list's gap of [lead] units, as a heading does; a
 * shelf right under a toolbar, whose own gap is that gap, passes none.
 */
internal fun <T> LazyListScope.shelfParts(
    shelf: Shelf<T>,
    empty: String,
    none: String,
    recovery: Recovery,
    pullable: Boolean = false,
    lead: Float = ListGap,
    body: LazyListScope.(ShelfPart<T>) -> Unit,
) {
    val parts = shelf.parts ?: return item { LoadingLine(Modifier.padding(top = zuneUnits(lead))) }
    if (parts.isEmpty()) return item { EmptyLine(none, Modifier.padding(top = zuneUnits(lead))) }
    for (part in parts) {
        val freshen = part.provider.apps?.takeIf { pullable }?.let { shelves -> { shelves.freshen(force = true) } }
        item(key = "heading-${part.provider.id}") { PartHeading(part.provider.name, freshen) }
        body(part)
        item(key = "end-${part.provider.id}") {
            PartEnd(part, empty, recovery, retry = { recovery.retry(); shelf.more(part.provider.id) }, more = { shelf.more(part.provider.id) })
        }
    }
}

/**
 * A provider's name over its part of a shelf, offering [freshen] as an action where it is given,
 * in a heading block [room] units tall.
 */
@Composable
internal fun PartHeading(name: String, freshen: (() -> Unit)? = null, room: Float = 38f) {
    Column(
        Modifier.semantics {
            heading()
            if (freshen != null) customActions = listOf(CustomAccessibilityAction("bring $name up to date") { freshen(); true })
        },
    ) {
        ListHeading(name, room)
    }
}

// Where the middle of the expand button's icon stands in its cell, in units.
private const val ExpandX = 36f
private const val ExpandY = 32f

@Composable
private fun PartEnd(part: ShelfPart<*>, empty: String, recovery: Recovery, retry: () -> Unit, more: () -> Unit) {
    val trouble = part.trouble
    when {
        part.loading -> LoadingLine()
        trouble != null -> TroubleLine(trouble, retry, recovery.signIn, signedOut = recovery.signedOut)
        part.items.isEmpty() && !part.more -> EmptyLine(empty)
        // The icon a little left of and above its cell's middle, as an expand button's stands.
        part.more -> RoundButton(
            ZuneIcon.More,
            RoundSpec.Expand,
            description = "more from ${part.provider.name}",
            iconAlignment = Alignment.TopStart,
            iconPadding = PaddingValues(start = zuneUnits(ExpandX - RoundSpec.Expand.icon / 2f), top = zuneUnits(ExpandY - RoundSpec.Expand.icon / 2f)),
            onClick = more,
        )
    }
}

/**
 * What a failed read's line can do when tapped: [retry] asks again, and [signIn], where the page
 * can open other pages, leads to where a lapsed sign-in is renewed; [signedOut], when given, is
 * the line that says where that is, for a page whose sign-ins are not under the media sources.
 */
internal class Recovery(val retry: () -> Unit, val signIn: (() -> Unit)?, val signedOut: String? = null)

@Composable
internal fun rememberRecovery(app: ZuneApp, open: ((Screen, HeroOrigin?) -> Unit)?): Recovery =
    remember(app, open) { Recovery({ retryAll(app) }, open?.let { { it(Screen.Sources, null) } }) }

// Every server in trouble, and every app catalogue whose own copy failed to read, is asked again.
private fun retryAll(app: ZuneApp) {
    app.sources.retry()
    for (provider in app.market.value) provider.apps?.takeIf { it.status.value?.failed == true }?.freshen(force = true)
}

/**
 * The one line for [trouble], after [label] when one is given: tapping it asks again where asking
 * again can help, or opens the media sources for a sign-in that has lapsed, when [signIn] is given.
 * [signedOut] replaces the lapsed sign-in's line where [signIn] leads somewhere else.
 */
@Composable
internal fun TroubleLine(
    trouble: MarketTrouble,
    retry: () -> Unit,
    signIn: (() -> Unit)? = null,
    label: String? = null,
    signedOut: String? = null,
) {
    val palette = LocalPalette.current
    val tap = when {
        trouble.retryable -> retry
        trouble == MarketTrouble.SignedOut -> signIn
        else -> null
    }
    EmptyLine(
        listOfNotNull(label, signedOut?.takeIf { trouble == MarketTrouble.SignedOut } ?: trouble.line).joinToString(": "),
        if (tap != null) Modifier.zunePress(highlight = palette.text, role = Role.Button, onClick = tap) else Modifier,
    )
}

/**
 * A line that is read out when it changes, as a read's or an install's progress and failure are
 * otherwise only seen. Only its stage is spoken: a running percentage shows but is left out of
 * what is read, so a download is announced as it starts and ends, not at every step between.
 */
internal fun Modifier.spokenAsStage(line: String): Modifier {
    val spoken = line.replace(Percent, "")
    return clearAndSetSemantics {
        contentDescription = spoken
        liveRegion = LiveRegionMode.Polite
    }
}

private val Percent = Regex(",? *\\d+%")

/** A list filling its section, running on [RunOut] units past its last item and clear of the navigation bar. */
@Composable
internal fun Listing(modifier: Modifier = Modifier, content: LazyListScope.() -> Unit) {
    val list = rememberLazyListState()
    LazyColumn(modifier.fillMaxSize().scrollBar(list), list, contentPadding = PaddingValues(bottom = listFoot() + zuneUnits(RunOut)), content = content)
}

/**
 * A line standing alone on a strip page while it has no strip (loading, or nothing to show):
 * placed where it will stay once the strip and the list under it are there, the list's gap below
 * the list's top, clear of the header's lower strokes.
 */
@Composable
internal fun StripPageLine(line: @Composable () -> Unit) {
    Box(Modifier.padding(top = zuneUnits(ListTop - StripTop + ListGap))) { line() }
}

/**
 * The marketplace's backdrop: [picture] dim behind the whole page, fading in late as the page arrives
 * under a scrim that comes early, and the other way about as it leaves.
 */
@Composable
internal fun MarketBackdrop(picture: String?) {
    val transition = LocalTransition.current
    ArtistBackdrop(
        picture,
        pictureAlpha = { arrived(transition, Accel.Firm::transform) },
        scrimAlpha = { arrived(transition, Settle.Firm::transform) },
    )
}

/**
 * The picture behind the marketplace's pages: the cover of the newest album of the first catalogue with
 * music, asked as the new releases shelf asks, so the answer kept for one serves the other. Null
 * while asking and when there is none.
 */
@Composable
internal fun rememberBackdropPicture(providers: List<MarketProvider>): String? {
    val first = providers.firstOrNull { it.music != null }
    val answer = rememberAnswer(first) { first?.music?.newReleases(PageAsk()) }
    return ((answer as? MarketResult.Found)?.value?.items)?.firstNotNullOfOrNull { it.artwork }
}
