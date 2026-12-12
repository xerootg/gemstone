package io.github.xerootg.gemstone.motion

import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed

/**
 * How one kind of screen moves when the user comes to it, goes deeper from it, goes back from it
 * and returns to it. Every screen declares one, and its parts read their moves from it rather
 * than each choosing its own: [timing] says how long the transitions take, [content] moves the
 * block under the header, [header] the title lines an item page puts under the header word, and
 * [strip] the section strip of a twist page (on home, the quick list in the strip at its left).
 * A missing [header] or [strip] takes the standard move for that part.
 */
data class ScreenMotion(
    val timing: NavTiming,
    val content: Moves,
    val header: Moves? = null,
    val strip: Moves? = null,
) {
    /** The section strip's moves: its own, or the standard strip's. */
    val stripMoves: Moves get() = strip ?: StandardStrip

    /**
     * Every kind of screen, in one table. A screen not declared otherwise is a [LibraryList].
     * Depths are in units behind the glass (negative is in front of it), offsets in units,
     * delays and lengths in frames.
     */
    companion object {
        /** A list page: it rises and comes forward, flies at the viewer going deeper, and returns from in front. */
        val LibraryList = ScreenMotion(NavTiming.Page, list())

        /**
         * A twist page in the library (music, an artist, contacts, the calendar and the like). Its
         * sections move only in depth and never rise or sink: in from behind, out toward the viewer
         * going deeper, back from in front, and dropping away on the way back. The strip moves on
         * its own (see [gemStrip]), never inside the sections' move.
         */
        val SectionList = ScreenMotion(NavTiming.Page, list(rise = 0f, sink = 0f))

        /** The artists and the genres: as [SectionList], but returning from barely in front, close to a plain fade. */
        val ShallowSectionList = ScreenMotion(NavTiming.Page, list(rise = 0f, sink = 0f, returnDepth = ShallowReturn))

        /** The messaging page: a slower arrival from further down, and its own strip. */
        val Messaging = ScreenMotion(NavTiming.Social, list(rise = 84f), strip = SocialStrip)

        /** The settings list: gone at once going deeper, and fading up late on a return, as home does. */
        val SettingsList = ScreenMotion(
            NavTiming.FadeUpOnReturn,
            list().copy(exitForward = Move.Vanish, enterBack = FadeUpFromPart),
        )

        /**
         * A setting's own page. It never rises or sinks: it comes forward from behind and drops
         * back. Going deeper it is gone at once; returning, it stays hidden while the deeper page
         * goes, then shows at part strength and brightens evenly, as the settings list does.
         */
        val SettingPage = ScreenMotion(
            NavTiming.FadeUpOnReturn,
            Moves(
                enterForward = Move(Away(z = 300f)),
                exitForward = Move.Vanish,
                enterBack = FadeUpFromPart,
                exitBack = Move(Away(z = 200f)),
            ),
        )

        /** A page that is typed into: it moves exactly as a setting's page does. */
        val Form = SettingPage

        /** A page about one thing (an album, a show): the title lines and the list fly in together from the lower right. */
        val ItemPage = ScreenMotion(NavTiming.Page, ItemBody, header = ItemTitle)

        /**
         * A genre's page: a calmer arrival. The title rises a little from just below and behind
         * over a longer move, and the list stays hidden until well after it, then fades in. Going
         * back the list is gone at once.
         */
        val GenrePage = ScreenMotion(
            NavTiming(GemMotion.frames(GenreFrames), GemMotion.Back, leave = GemMotion.Forward, settle = GemMotion.frames(GenreListFade + 1)),
            ItemBody.copy(enterForward = Move(Away(), delay = GenreFrames + 1, frames = GenreListFade), exitBack = Move.Vanish),
            header = ItemTitle.copy(enterForward = Move(Away(y = 10f, z = 50f), frames = GenreFrames)),
        )

        /**
         * Home. The menu goes deeper like any list and comes back late, fading up from part
         * strength once the header word has landed. The quick list in the strip only fades where
         * it is: out going deeper, and in from the very start of a return, without waiting.
         */
        val Home = ScreenMotion(
            NavTiming.FadeUpOnReturn,
            list().copy(enterBack = Move(Away(opacity = FadeUpStart))),
            strip = list().copy(
                exitForward = Move(Away()),
                enterBack = Move(Away(), frames = BackFrames, early = true),
            ),
        )

        /** Now playing: slower both ways. The player moves each of its parts its own way. */
        val NowPlaying = ScreenMotion(NavTiming.NowPlaying, Block)

        /** Now playing's song list grows out of the lower left, small and deep, and shrinks back there. */
        val NowPlayingList = ScreenMotion(NavTiming.NowPlaying, QueueList, header = QueueList)

        /** A conversation: its line and its messages move as blocks in depth, never rising. */
        val Conversation = ScreenMotion(NavTiming.Page, Block, header = Block)

        /** The pictures page: the grid moves more gently than other content. */
        val Pictures = ScreenMotion(NavTiming.Page, Grid)

        /** One album's or month's pictures: the grid as on the pictures page, under a title that rises a little. */
        val PictureFolder = ScreenMotion(NavTiming.Page, Grid, header = FolderTitle)

        /** The video player and the picture viewer turn over like a card; their parts hold still meanwhile. */
        val Flip = ScreenMotion(NavTiming.Flip, Moves())

        /**
         * The marketplace's front page: the entries come up from behind and below and sink away
         * going back. They stay put while a tapped word grows into the next page's header, and
         * coming back they are simply there once the return is over.
         */
        val StoreFront = ScreenMotion(
            NavTiming.Page,
            Moves(
                enterForward = Move(Away(y = 100f, z = 300f)),
                enterBack = Move.AtEnd,
                exitBack = Move(Away(y = 60f, z = 300f)),
            ),
        )

        /** A marketplace twist page: the content comes forward without rising, under the store's strip. */
        val StorePage = ScreenMotion(NavTiming.Page, list(rise = 0f), strip = StoreStrip)

        /** The charts: as a store page, with the strip growing in from a nearer start. */
        val StoreChart = ScreenMotion(NavTiming.Page, list(rise = 0f), strip = ChartStrip)

        /** The marketplace's apps: as the charts, the content holding still while the user goes deeper. */
        val StoreApps = StoreChart.copy(content = StoreChart.content.stillLeavingForward())

        /** One category of apps: a list that holds still while the user goes deeper. */
        val StoreShelf = LibraryList.copy(content = LibraryList.content.stillLeavingForward())

        /** An album from a catalogue: its title comes forward from behind and is simply there on a return. */
        val StoreAlbum = ScreenMotion(NavTiming.Page, Block, header = storeTitle(Settle.Standard))

        /** A song from a catalogue: as an album, settling more softly throughout. */
        val StoreSong = ScreenMotion(
            NavTiming.Page,
            Moves(
                enterForward = Move(Away(z = 300f), Settle.Soft),
                exitForward = Move(Away(z = -300f), Settle.Soft),
                enterBack = Move(Away(z = -200f), Settle.Soft),
                exitBack = Move(Away(z = 200f), Settle.Soft),
            ),
            header = storeTitle(Settle.Soft),
        )
    }
}

/** The screen being drawn's motion; the navigator provides it for each screen it shows. */
val LocalScreenMotion = compositionLocalOf { ScreenMotion.LibraryList }

/**
 * The block of content under a header, moving as its screen declares. [adjust] may change the
 * moves for what is on show (the section in view, say); it is read as the block is drawn.
 * [inner] is the block's own movement, drawn inside the screen's (see [gemMotion]).
 */
fun Modifier.gemContent(adjust: (Moves) -> Moves = { it }, inner: Modifier = Modifier): Modifier = composed {
    val moves = LocalScreenMotion.current.content
    gemMotion({ adjust(moves) }, inner)
}

/** An item page's title lines, moving as their screen declares. */
fun Modifier.gemHeader(): Modifier = composed { gemMotion(LocalScreenMotion.current.header ?: ItemTitle) }

/** A twist page's section strip (on home, the quick list), moving as its screen declares. */
fun Modifier.gemStrip(): Modifier = composed { gemMotion(LocalScreenMotion.current.stripMoves) }

/**
 * The small line under a twist page's strip: it comes and goes with the strip, but on a return it
 * settles from in front as content does rather than fading in place.
 */
fun Modifier.gemStripLine(): Modifier = composed {
    gemMotion(LocalScreenMotion.current.stripMoves.copy(enterBack = StripLineReturn))
}

/**
 * The block of content under a page's header, for a part inside it to take the block's move
 * over. A twist's strip must move on its own, never inside its sections' move, so the twist
 * takes the move onto its sections alone (see [gemContentTaken]) and the block holds still while
 * it does; anything the page shows in place of a twist moves with the block as before.
 */
@Stable
class ContentLayer internal constructor(private val adjusting: State<(Moves) -> Moves>) {
    private var takers by mutableIntStateOf(0)

    /** Whether a part inside has taken the block's move. */
    val taken: Boolean get() = takers > 0

    internal fun adjust(moves: Moves): Moves = adjusting.value(moves)

    internal fun take() {
        takers++
    }

    internal fun release() {
        takers--
    }
}

/** The page's content block, when the part being drawn sits inside one. */
val LocalContentLayer = compositionLocalOf<ContentLayer?> { null }

/** A block of content whose move a part inside may take over; [adjust] is as for [gemContent]. */
@Composable
fun rememberContentLayer(adjust: (Moves) -> Moves): ContentLayer {
    val latest = rememberUpdatedState(adjust)
    return remember { ContentLayer(latest) }
}

/** The content block, moving as its screen declares until a part inside takes its move, then still. */
fun Modifier.gemContent(layer: ContentLayer): Modifier = gemContent({ if (layer.taken) Still else layer.adjust(it) })

/**
 * The part that takes over the move of the content block it sits in, so the parts beside it in
 * the block (a twist's strip) are left to move on their own. Outside any block it moves as plain
 * content.
 */
fun Modifier.gemContentTaken(): Modifier = composed {
    val layer = LocalContentLayer.current
    DisposableEffect(layer) {
        layer?.take()
        onDispose { layer?.release() }
    }
    gemContent(if (layer != null) layer::adjust else { moves -> moves })
}

/** No move in any phase. */
private val Still = Moves()

/** How far a list rises as it arrives, and sinks as it leaves on the way back, in units. */
private const val Rise = 65f

/** How far in front of the glass a list returns from: most from well in front, some from barely. */
private const val DeepReturn = -200f
private const val ShallowReturn = -50f

/** The back transition's length in frames, and the strength a late fade-up starts from. */
private const val BackFrames = 19
private const val FadeUpStart = 0.4f

/** A genre page's arrival, and how long its list then takes to fade in, in frames. */
private const val GenreFrames = 39
private const val GenreListFade = 14

/**
 * A list block: in from behind, rising [rise] units; out toward the viewer going deeper; back
 * from [returnDepth]; and dropping away, sinking [sink] units, on the way back.
 */
private fun list(rise: Float = Rise, returnDepth: Float = DeepReturn, sink: Float = Rise) = Moves(
    enterForward = Move(Away(y = rise, z = 300f)),
    exitForward = Move(Away(z = -300f), Settle.Soft),
    enterBack = Move(Away(z = returnDepth), Settle.Soft),
    exitBack = Move(Away(y = sink, z = 200f)),
)

/** On a return that waits, the part shows at part strength once the wait is over and brightens evenly. */
private val FadeUpFromPart = Move(Away(opacity = FadeUpStart), LinearEasing)

/** A block on a page whose blocks move on their own: in from behind, out toward the viewer, back by dropping away, and returning from in front. */
private val Block = Moves(
    enterForward = Move(Away(z = 300f)),
    exitForward = Move(Away(z = -300f), Settle.Soft),
    enterBack = Move(Away(z = DeepReturn), Settle.Soft),
    exitBack = Move(Away(z = 200f)),
)

// An item page's parts arrive together from small, low and to the right, deep in the screen.
// Going back they shrink a little and drop away fast; coming back to the page the list settles
// from in front while the title waits for the end.
private val ItemExitBack = Move(Away(x = 20f, y = 10f, z = 50f, scale = 0.9f), Settle.Hard, frames = 10)

private val ItemTitle = Moves(
    enterForward = Move(Away(x = 192f, y = 220f, z = 600f, scale = 0.4f)),
    exitForward = Move.Vanish,
    enterBack = Move.AtEnd,
    exitBack = ItemExitBack,
)

private val ItemBody = Moves(
    enterForward = Move(Away(x = 192f, y = 120f, z = 600f, scale = 0.4f)),
    exitForward = Move(Away(z = -300f), Settle.Soft),
    enterBack = Move(Away(z = DeepReturn), Settle.Soft),
    exitBack = ItemExitBack,
)

// The strip leaving on back, as on every strip page: back and down a little, gone quickly.
private val StripExitBack = Move(Away(y = 10f, z = 400f), Settle(70), frames = 11)

// Coming back to a strip page the strip simply fades up where it rests, evenly, over the back
// time; the small line under it settles from in front with the content.
private val StripReturn = Move(Away(), LinearEasing)
private val StripLineReturn = Move(Away(z = DeepReturn), Settle.Soft)

/**
 * The strip waits while the page comes in, then grows into place from below and to the right. It
 * holds still while the user goes deeper, and fades up in place on a return.
 */
private val StandardStrip = Moves(
    enterForward = Move(Away(x = 100f, y = 95f, scale = 0.2f), delay = 13, frames = 16),
    enterBack = StripReturn,
    exitBack = StripExitBack,
)

/**
 * The messaging page's strip: it starts much further down and takes longer to grow into place,
 * and coming back to the page it simply appears once the return is over.
 */
private val SocialStrip = Moves(
    enterForward = Move(Away(x = 87f, y = 175f, scale = 0.2f), delay = 13, frames = 26),
    enterBack = Move.AtEnd,
    exitBack = StripExitBack,
)

/** The marketplace's strip pages: the strip waits, then grows in from small, right of centre and below. */
private val StoreStrip = Moves(
    enterForward = Move(Away(x = 87f, y = 95f, scale = 0.2f), delay = 13, frames = 16),
    enterBack = StripReturn,
    exitBack = StripExitBack,
)

/** The charts and the app list grow their strip in from a nearer start, near the left. */
private val ChartStrip = Moves(
    enterForward = Move(Away(x = 27f, y = 95f, scale = 0.4f), delay = 13, frames = 16),
    enterBack = StripReturn,
    exitBack = StripExitBack,
)

/**
 * A catalogue item's title: in from behind as the page arrives, still while the page goes deeper,
 * dropping away on the way back, and simply there once a return is over. [easing] is how it
 * settles, coming and going.
 */
private fun storeTitle(easing: Easing) = Moves(
    enterForward = Move(Away(z = 300f), easing),
    enterBack = Move.AtEnd,
    exitBack = Move(Away(z = 200f), easing),
)

/**
 * A pictures grid, more gently than other content: in from behind with a softer settle, out
 * toward the viewer or dropping back with a firmer one, and returning from in front, all in
 * depth and without rising or sinking.
 */
private val Grid = Moves(
    enterForward = Move(Away(z = 300f), Settle(40)),
    exitForward = Move(Away(z = -300f), Settle.Firm),
    enterBack = Move(Away(z = DeepReturn), Settle(40)),
    exitBack = Move(Away(z = 200f), Settle.Firm),
)

/**
 * A folder's title rises a little from just behind the page as it arrives, is gone the moment the
 * owner goes deeper, sinks back on the way out, and coming back simply appears once the return is over.
 */
private val FolderTitle = Moves(
    enterForward = Move(Away(y = 10f, z = 40f)),
    exitForward = Move.Vanish,
    enterBack = Move.AtEnd,
    exitBack = Move(Away(y = 10f, z = 40f), Settle.Firm),
)

// The song list grows out of the lower left, small and deep, and shrinks back there on the way out.
private val QueueList = Moves(
    enterForward = Move(Away(x = -100f, y = 300f, z = 200f, scale = 0.2f)),
    exitForward = Move(Away(z = -200f)),
    enterBack = Move(Away(z = DeepReturn), Settle.Soft),
    exitBack = Move(Away(x = -100f, y = 300f, z = 300f, scale = 0.4f), Settle.Firm),
)
