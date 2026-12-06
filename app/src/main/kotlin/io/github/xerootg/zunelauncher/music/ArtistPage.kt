package io.github.xerootg.zunelauncher.music

import io.github.xerootg.zunelauncher.ui.baselineAt
import io.github.xerootg.zunelauncher.ui.hangFrom
import io.github.xerootg.zunelauncher.ui.TypeText
import androidx.compose.foundation.lazy.rememberLazyListState
import io.github.xerootg.zunelauncher.ui.scrollBar
import io.github.xerootg.zunelauncher.ui.RowText
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.LastBaseline
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.util.lerp
import io.github.xerootg.zunelauncher.Screen
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.media.Artist
import io.github.xerootg.zunelauncher.media.ArtistInfo
import io.github.xerootg.zunelauncher.media.CatalogueAnswer
import io.github.xerootg.zunelauncher.media.MarketAlbum
import io.github.xerootg.zunelauncher.media.MarketProvider
import io.github.xerootg.zunelauncher.media.MarketSong
import io.github.xerootg.zunelauncher.media.MixSeed
import io.github.xerootg.zunelauncher.media.mixerOf
import io.github.xerootg.zunelauncher.media.RelatedArtist
import io.github.xerootg.zunelauncher.market.MarketActions
import io.github.xerootg.zunelauncher.market.PartHeading
import io.github.xerootg.zunelauncher.market.TroubleLine
import io.github.xerootg.zunelauncher.market.rememberMarketActions
import io.github.xerootg.zunelauncher.motion.Accel
import io.github.xerootg.zunelauncher.motion.HeroOrigin
import io.github.xerootg.zunelauncher.motion.HoldTiming
import io.github.xerootg.zunelauncher.offline.rememberOnPhone
import io.github.xerootg.zunelauncher.motion.LocalTransition
import io.github.xerootg.zunelauncher.motion.Phase
import io.github.xerootg.zunelauncher.motion.Settle
import io.github.xerootg.zunelauncher.motion.TransitionScope
import io.github.xerootg.zunelauncher.motion.rememberHold
import io.github.xerootg.zunelauncher.motion.zuneHold
import io.github.xerootg.zunelauncher.motion.zunePress
import io.github.xerootg.zunelauncher.sources.troubleLine
import io.github.xerootg.zunelauncher.ui.LocalPalette
import io.github.xerootg.zunelauncher.ui.RoundButton
import io.github.xerootg.zunelauncher.ui.RoundSpec
import io.github.xerootg.zunelauncher.ui.ZuneIcon
import io.github.xerootg.zunelauncher.ui.ZunePivot
import io.github.xerootg.zunelauncher.ui.ZuneScreen
import io.github.xerootg.zunelauncher.ui.ToolbarAction
import io.github.xerootg.zunelauncher.ui.ZuneToolbar
import io.github.xerootg.zunelauncher.ui.ZuneType
import io.github.xerootg.zunelauncher.ui.zuneUnits
import io.github.xerootg.zunelauncher.ui.AllLines
import io.github.xerootg.zunelauncher.ui.Shaded
import io.github.xerootg.zunelauncher.ui.ZuneText
import io.github.xerootg.zunelauncher.ui.RunOut
import io.github.xerootg.zunelauncher.ui.listFoot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val Sections = listOf("albums", "songs", "about", "pictures", "related")

private const val CannotRead = "cannot read this from the server right now; tap to try again"

// How many of a catalogue's albums and songs show before the expand button shows the rest.
private const val FirstStoreAlbums = 4
private const val FirstStoreSongs = 5

/** An answer that may be null, told apart from no answer yet. */
private class Answer(val info: ArtistInfo?)

/**
 * One artist as a twist page: their albums and songs, and what is known of them: the biography,
 * pictures, and artists like them. Their picture, where there is one, lies dim behind the whole
 * page.
 *
 * What the artist's own source knows always comes first. Where it has nothing (the phone's own
 * music keeps no such thing, and a server may know little of an artist), the catalogues switched
 * on in settings that can look artists up are asked, once, as the page opens, and the first that
 * knows the artist fills the gap, with one small line naming it. The albums and songs sections
 * list the owner's own, then under the catalogue's name what it has of the artist that the owner
 * does not. Nobody knowing leaves each section in place, greyed, saying what would fill it; a
 * source or catalogue that could not answer says so in one line, and tapping it asks again. The
 * owner's own albums and songs never wait for a catalogue.
 *
 * The picture fades in late as the page arrives, under a scrim that comes early, so it never
 * shows undimmed; leaving, the two fade the other way about.
 */
@Composable
fun ArtistPage(app: ZuneApp, artist: Artist, open: (Screen, HeroOrigin?) -> Unit) {
    val actions = rememberMusicActions(app, open)
    val onPhone = app.offline.rememberOnPhone()
    val market = rememberMarketActions(app, open)
    val source = actions.source
    val albums = rememberMedia(source, artist.id) { albums(artist.id) }
    val tracks = rememberMedia(source, artist.id) { tracks(artist.id) }
    // Read again when the sources change, as the lists are: one may be removed or added while open.
    val revision by source.revision.collectAsState()
    val knows = remember(source, artist.id, revision) { source.knowsArtists(artist.id) }
    var attempt by remember { mutableIntStateOf(0) }
    val info = rememberMedia(source, artist.id, knows, attempt) { Answer(if (knows) artistInfo(artist.id) else null) }
    val troubles by app.library.troubles.collectAsState()
    val trouble = troubles.firstOrNull { it.source == artist.id.source }?.trouble
    val own = SourceSide(knows, info != null, info?.info, trouble)
    val catalogue = rememberCatalogue(app, artist.name)
    // Read with the catalogues, so switching the one that makes mixes on or off lights or greys the button.
    val catalogues by app.market.collectAsState()
    val mixBlocked = remember(catalogues, artist.name) { mixBlocked(MixSeed.Artist(artist.name), mixerOf(catalogues)?.id) }
    // The owner's own artists, to link a catalogue's related artists to; read only once there are some to link.
    val linking = catalogue.side.known.any { (_, details) -> details.related.isNotEmpty() }
    val library = rememberMedia(source, linking) { if (linking) artists() else emptyList() }
    val retrySource: () -> Unit = {
        app.sources.retry()
        attempt++
    }
    val transition = LocalTransition.current
    Box(Modifier.fillMaxSize()) {
        ArtistBackdrop(
            ArtistFill.backdrop(own, catalogue.side),
            pictureAlpha = { arrived(transition, Accel.Firm::transform) },
            scrimAlpha = { arrived(transition, Settle.Firm::transform) },
        )
        ZuneScreen(artist.name.lowercase(), contentTop = 65f) {
            HoldTiming {
                ZunePivot(Sections, caption = artist.name) { page ->
                    when (page) {
                        0 -> Listing {
                            toolbar(actions, artist, mixBlocked)
                            albums?.let { albumRows(actions, it) }
                            storeAlbums(market, ArtistFill.albums(catalogue.side, albums), catalogue.retry)
                        }
                        1 -> Listing {
                            toolbar(actions, artist, mixBlocked)
                            tracks?.let { songRows(actions, it, onPhone) }
                            storeSongs(market, ArtistFill.songs(catalogue.side, tracks), catalogue.retry)
                        }
                        2 -> Section(
                            ArtistFill.section(own, catalogue.side, "no biography", { it.biography.ifBlank { null } }, { it.description.ifBlank { null } }),
                            retrySource,
                            catalogue.retry,
                            above = { ArtistName(artist.name) },
                        ) { biography, from -> Biography(artist.name, biography, from) }
                        3 -> {
                            val fill = ArtistFill.pictures(own, catalogue.side)
                            Section(fill, retrySource, catalogue.retry, lineTop = ArtistLayout.LeadInStandIn) { pictures, from ->
                                Pictures(artist.name, pictures, from, partly = (fill as? Fill.Shown)?.partly == true)
                            }
                        }
                        else -> Section(
                            ArtistFill.section(
                                own,
                                catalogue.side,
                                "no related artists",
                                { it.related.ifEmpty { null } },
                                { ArtistFill.related(it, library.orEmpty(), artist.id.source).ifEmpty { null } },
                            ),
                            retrySource,
                            catalogue.retry,
                            lineTop = ArtistLayout.LeadInStandIn,
                        ) { related, from -> Related(actions, related, from) }
                    }
                }
            }
        }
    }
}

/** What the catalogues said of an artist, and how to ask them again after one could not answer. */
private class Catalogue(val side: CatalogueSide, val retry: () -> Unit)

/**
 * The catalogues switched on that can look artists up, asked about [name] off the main thread as
 * the page opens, and asked again only when that set changes or a failed answer is tapped.
 * Answers are kept for the session, so coming back to the page asks nothing.
 */
@Composable
private fun rememberCatalogue(app: ZuneApp, name: String): Catalogue {
    val market by app.market.collectAsState()
    val providers = remember(market) { market.filter { it.artistLookup != null } }
    var attempt by remember { mutableIntStateOf(0) }
    val answers by produceState<List<CatalogueAnswer>?>(null, providers, name, attempt) {
        value = null
        value = withContext(Dispatchers.Default) { app.artistLookups.find(providers, name) }
    }
    return Catalogue(CatalogueSide(providers.isNotEmpty(), answers)) { attempt++ }
}

/** How far the page has arrived, 0..1, through [curve]: running up as it arrives and down as it leaves. */
internal fun arrived(transition: TransitionScope, curve: (Float) -> Float): Float {
    val p = transition.progress()
    return when (transition.phase) {
        Phase.Idle -> 1f
        Phase.EnterForward, Phase.EnterBack -> curve(p)
        Phase.ExitForward, Phase.ExitBack -> curve(1f - p)
    }
}

/**
 * Mix, then play and add, over the albums and the songs alike. While a mix cannot be started the
 * button stays in its place, greyed, and the line under the toolbar says why.
 */
private fun LazyListScope.toolbar(actions: MusicActions, artist: Artist, mixBlocked: String?) {
    val mix = ToolbarAction(ZuneIcon.Mix, mixBlocked?.let { "start a mix, unavailable: $it" } ?: "start a mix of this artist", enabled = mixBlocked == null) {
        actions.mix.start(artist.name, MixSeed.Artist(artist.name))
    }
    item {
        Column(Modifier.padding(top = zuneUnits(16f))) {
            // The heading over the list follows the toolbar directly.
            ZuneToolbar(listOf(mix) + playAndQueue(actions, artist.id), gap = 0f)
            // The greyed button already speaks the reason; the line is for the eye only, not read twice.
            if (mixBlocked != null) EmptyLine(mixBlocked, Modifier.clearAndSetSemantics {}, color = LocalPalette.current.text.copy(alpha = 0.4f))
        }
    }
}

@Composable
private fun Listing(content: LazyListScope.() -> Unit) {
    val list = rememberLazyListState()
    LazyColumn(
        Modifier.fillMaxSize().scrollBar(list),
        list,
        contentPadding = PaddingValues(bottom = listFoot() + zuneUnits(RunOut)),
        content = content,
    )
}

/**
 * One section about the artist: its [content], with the name of the catalogue it came from when
 * it did not come from the artist's own source, or the one line that stands in for it. A line
 * saying the source could not be read asks it again when tapped ([retrySource]), and one saying a
 * catalogue could not answer asks the catalogues again ([retryCatalogue]).
 *
 * The stand-in line comes [lineTop] units down, where the section's content would start, or
 * a list's gap under [above], what the section shows whatever its state.
 */
@Composable
private fun <T> Section(
    fill: Fill<T>,
    retrySource: () -> Unit,
    retryCatalogue: () -> Unit,
    lineTop: Float = 0f,
    above: (@Composable () -> Unit)? = null,
    content: @Composable (T, String?) -> Unit,
) {
    val palette = LocalPalette.current
    if (fill is Fill.Shown) return content(fill.value, fill.from)
    // In a list like the content's own, so on a short or turned screen the line and its retry
    // can still be scrolled to under a tall name.
    Listing {
        item {
            Column(Modifier.padding(top = zuneUnits(lineTop))) {
                if (above != null) {
                    above()
                    Spacer(Modifier.height(zuneUnits(ArtistLayout.NameStandIn)))
                }
                when (fill) {
                    is Fill.Shown -> Unit
                    Fill.Loading -> LoadingLine()
                    is Fill.SourceFailed -> EmptyLine(fill.trouble?.let(::troubleLine) ?: CannotRead, Modifier.zunePress(highlight = palette.text, onClick = retrySource))
                    // These lines end with what to do, so they take every line they need.
                    is Fill.CatalogueFailed -> TroubleLine(fill.trouble, retryCatalogue, label = fill.name)
                    is Fill.Missing -> EmptyLine(fill.line, color = palette.text.copy(alpha = 0.4f))
                }
            }
        }
    }
}

/** A picture tile's name: a short bold line, shaded as it lies over the picture. */
private val PictureName = ZuneType.Strong.copy(shadow = Shaded)

/**
 * The small line naming the catalogue a section came from, or some of it when [partly]: its line
 * box [top] units below what comes before it, and [bottom] units clear of what follows.
 */
@Composable
private fun FromLine(from: String, top: Float = 0f, bottom: Float = 0f, partly: Boolean = false) {
    RowText(
        if (partly) "some from $from" else "from $from",
        ZuneType.Note,
        LocalPalette.current.text.copy(alpha = 0.6f),
        Modifier.padding(start = zuneUnits(8f)).hangFrom(top, ZuneType.Note).padding(bottom = zuneUnits(bottom)),
    )
}

/**
 * A catalogue's albums of the artist under its name, as album rows, opening their marketplace
 * pages; a few show first, and the expand button shows the rest.
 */
private fun LazyListScope.storeAlbums(market: MarketActions, store: Store<MarketAlbum>, retry: () -> Unit) =
    storeRows(store, FirstStoreAlbums, retry) { provider, _, _, album ->
        val name = rememberPlace()
        val cover = rememberPlace()
        // On the artist's own page their name says nothing, so the year does when known.
        PictureRow(album.title, album.year?.toString() ?: album.artist, album.artwork, Modifier, name, cover, onLongClick = { market.albumMenu(provider, album) }) {
            market.openAlbum(provider, album, HeroOrigin("market-album-${provider.id}-${album.key}", name.rect, cover.rect))
        }
    }

/** A catalogue's best-known songs of the artist under its name, as song rows, each playing the list from itself. */
private fun LazyListScope.storeSongs(market: MarketActions, store: Store<MarketSong>, retry: () -> Unit) =
    storeRows(store, FirstStoreSongs, retry, headingRoom = SongHeadingRoom) { _, songs, index, song ->
        SongRow(
            title = song.title,
            detail = song.album.ifBlank { song.artist },
            onLongClick = { market.songMenu(song) },
            onClick = { market.play(songs, index) },
        )
    }

/**
 * The catalogue's part of a section: nothing when no catalogue knows the artist, the loading line
 * while one is asked, its name and why it could not answer, or its name and its [row]s, the first
 * [first] of them until the expand button is tapped. Its name heads it as the owner's own rows
 * are headed, in a block [headingRoom] units tall.
 */
private fun <T> LazyListScope.storeRows(
    store: Store<T>,
    first: Int,
    retry: () -> Unit,
    headingRoom: Float = 38f,
    row: @Composable (MarketProvider, List<T>, Int, T) -> Unit,
) {
    when (store) {
        Store.None -> Unit
        Store.Loading -> item(key = "store-loading") { LoadingLine() }
        is Store.Failed -> {
            item(key = "store-heading") { PartHeading(store.provider.name, room = headingRoom) }
            item(key = "store-trouble") { TroubleLine(store.trouble, retry) }
        }
        is Store.Shown -> {
            item(key = "store-heading") { PartHeading(store.provider.name, room = headingRoom) }
            item(key = "store-rows") {
                var expanded by rememberSaveable { mutableStateOf(false) }
                val shown = if (expanded) store.items else store.items.take(first)
                Column {
                    shown.forEachIndexed { index, item -> row(store.provider, store.items, index, item) }
                    if (!expanded && store.items.size > first) {
                        RoundButton(ZuneIcon.More, RoundSpec.Expand, description = "more from ${store.provider.name}") { expanded = true }
                    }
                }
            }
        }
    }
}

/** The artist's name, very large over two lines at most, the catalogue it came [from] if any, and the biography. */
@Composable
private fun Biography(name: String, biography: String, from: String?) {
    Listing {
        item { ArtistName(name) }
        if (from != null) item { FromLine(from, top = 8f) }
        item {
            // Its first line's box starts 16 below the name's block, and it runs to the screen's edge.
            ZuneText(
                biography,
                ZuneType.Biography,
                Modifier.padding(start = zuneUnits(8f)).hangFrom(16f, ZuneType.Biography),
                maxLines = AllLines,
            )
        }
    }
}

/**
 * The artist's name over the biography, wrapping at the screen's edge onto a second line at most.
 * Its block is a fixed height for each line it takes ([ArtistLayout.nameHeight]), not the face's
 * own line height, so what follows starts at the same place whatever the face.
 */
@Composable
private fun ArtistName(name: String) {
    val unit = zuneUnits(1f)
    TypeText(
        name,
        ZuneType.Huge.copy(color = LocalPalette.current.text),
        Modifier
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
                val u = unit.toPx()
                val lines = ArtistLayout.linesSpanned(placeable[FirstBaseline].toFloat(), placeable[LastBaseline].toFloat(), ArtistLayout.NamePitch * u)
                layout(placeable.width, (ArtistLayout.nameHeight(lines) * u).roundToInt()) { placeable.place(0, 0) }
            }
            .padding(start = zuneUnits(8f))
            .hangFrom(ArtistLayout.NameTop, ZuneType.Huge),
        maxLines = 2,
    )
}

/**
 * The section's first stretch, as tall as the toolbar and heading over the albums, with the line
 * naming the catalogue the section came [from] where that heading stands.
 */
@Composable
private fun LeadIn(from: String?, partly: Boolean = false) {
    Box(Modifier.fillMaxWidth().height(zuneUnits(ArtistLayout.LeadIn))) {
        if (from != null) FromLine(from, top = ArtistLayout.LeadInLine, partly = partly)
    }
}

/**
 * The artist's pictures two across, each under a light wash with its number large in the top
 * corner and the artist's name low down, the two together at 0.7; one picture alone is one tile
 * of the same grid. Each tile keeps its picture at its top, two in from its left, so rows sit
 * together as one grid. The text is clipped to the picture, so a long name cannot spill into the
 * next tile, and each tile reads out as one picture of so many.
 */
@Composable
private fun Pictures(name: String, pictures: List<String>, from: String?, partly: Boolean) {
    val palette = LocalPalette.current
    val ink = palette.text.copy(alpha = 0.7f)
    Listing {
        item { LeadIn(from, partly) }
        itemsIndexed(pictures.chunked(2)) { row, pair ->
            Row {
                pair.forEachIndexed { column, picture ->
                    val number = row * 2 + column + 1
                    Box(
                        Modifier.size(zuneUnits(136f), zuneUnits(100f)).clearAndSetSemantics {
                            contentDescription = "picture $number of ${pictures.size}, $name"
                        },
                    ) {
                        val photo = Modifier.padding(start = zuneUnits(2f)).size(zuneUnits(132f), zuneUnits(96f))
                        CroppedArt(picture, zuneUnits(132f), zuneUnits(96f), photo, alignment = PictureCrop, standIn = StandIn(palette.text.copy(alpha = 0.1f)))
                        // Placed from the picture's corner by their baselines: the number's line
                        // box 3 in and 10 down, the name's 4 in and 76 down.
                        Box(photo.clipToBounds().lightWash(palette.background)) {
                            RowText("$number", PictureCount, ink, Modifier.padding(start = zuneUnits(3f)).hangFrom(10f, PictureCount))
                            RowText(name, PictureName, ink, Modifier.padding(start = zuneUnits(4f), end = zuneUnits(4f)).hangFrom(76f, PictureName))
                        }
                    }
                }
            }
        }
    }
}

/** A picture tile's number, shaded as it lies over the picture. */
private val PictureCount = ZuneType.PictureCount.copy(shadow = Shaded)

// The parts of a picture kept when it is cropped into a tile: a band nearer the top than the middle.
private val PictureCrop = BiasAlignment(0f, ArtistLayout.PictureBias)
private val RelatedCrop = BiasAlignment(0f, ArtistLayout.RelatedBias)

/**
 * Artists like this one, each a full-width picture with their name over its lower half, after
 * the name of the catalogue they came [from] if any. One in the owner's library opens their own
 * page; one that is not stays in its place, greyed, saying so.
 */
@Composable
private fun Related(actions: MusicActions, related: List<RelatedArtist>, from: String?) {
    Listing {
        item { LeadIn(from) }
        items(related) { RelatedTile(actions, it) }
    }
}

/**
 * One related artist: a picture 128 units tall at the top of a 132-unit tile, the artist's name
 * hanging from 58 down in it. Held, a thin frame and a highlight light over the picture, and the
 * box standing in for a missing picture deepens with them.
 */
@Composable
private fun RelatedTile(actions: MusicActions, related: RelatedArtist) {
    val palette = LocalPalette.current
    val hold = rememberHold()
    val artist = related.artist
    val name = rememberPlace()
    val tile = Modifier.fillMaxWidth().height(zuneUnits(132f))
    val photo = Modifier.size(zuneUnits(256f), zuneUnits(128f))
    Box(
        if (artist == null) {
            tile
        } else {
            tile.zuneHold(hold, { actions.menuFor(artist.name, artist.id) }, onClick = {
                actions.open(Screen.MusicArtist(artist), HeroOrigin(artist.id.encoded, name.rect))
            })
        }.padding(horizontal = zuneUnits(8f)).clipToBounds(),
    ) {
        // The stand-in lies under the picture, which covers it once loaded. A box of the page's
        // own colour would vanish on a light page, so there it is the faint grey, dark enough to
        // deepen visibly while held and light enough for the name over it.
        val standIn = if (palette.isDark) palette.background else palette.faint
        Box(photo.drawBehind { drawRect(standIn, alpha = lerp(0.4f, 1f, hold.level)) })
        CroppedArt(related.picture, zuneUnits(256f), zuneUnits(128f), placeholder = false, alignment = RelatedCrop)
        Box(photo.lightWash(palette.background))
        Box(
            photo.drawWithContent {
                val level = hold.level
                if (level > 0f) {
                    drawRect(palette.text, alpha = 0.16f * level)
                    // Inside the edge, since the tile clips anything past it.
                    val w = FrameUnits * size.width / 256f
                    drawRect(palette.text, Offset(w / 2f, w / 2f), Size(size.width - w, size.height - w), level, Stroke(w))
                }
            },
        )
        // Hung from the top of a block 248 wide, 6 in and 58 down, so a long name takes a second
        // line below the first. One not in the library keeps to one line, with the line saying so
        // under it.
        RowText(
            related.name,
            RelatedName,
            palette.text.copy(alpha = if (artist == null) 0.4f else 1f),
            Modifier.padding(start = zuneUnits(6f)).width(zuneUnits(248f)).hangFrom(58f, RelatedName).trackPlace(name),
            maxLines = if (artist == null) 1 else 2,
            glow = hold::level,
        )
        if (artist == null) {
            RowText("not in your library", ZuneType.Line, palette.text.copy(alpha = 0.6f), Modifier.padding(start = zuneUnits(6f)).baselineAt(112f))
        }
    }
}

// The frame a held tile shows, in units.
private const val FrameUnits = 1f

/** A related artist's name: lines a little closer than the size's own, shaded over the picture. */
private val RelatedName = ZuneType.TileName.copy(lineHeight = 46.5.sp, shadow = Shaded)

/**
 * A light wash of the page's [colour] over a picture, a little deeper at the top than at the
 * foot, so the picture shows through; the text on it carries its own shadow for contrast.
 */
private fun Modifier.lightWash(colour: Color): Modifier = background(
    Brush.verticalGradient(0f to colour.copy(alpha = WashTop), 1f to colour.copy(alpha = WashFoot)),
)

private const val WashTop = 0.25f
private const val WashFoot = 0.1f
