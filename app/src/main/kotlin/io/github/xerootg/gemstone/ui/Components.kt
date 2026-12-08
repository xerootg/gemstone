package io.github.xerootg.gemstone.ui

import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.util.lerp
import androidx.compose.animation.core.tween
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import io.github.xerootg.gemstone.motion.Away
import io.github.xerootg.gemstone.motion.LocalBack
import io.github.xerootg.gemstone.motion.Move
import io.github.xerootg.gemstone.motion.Moves
import io.github.xerootg.gemstone.motion.GemMotion
import io.github.xerootg.gemstone.motion.gemMotion
import io.github.xerootg.gemstone.motion.LocalTransition
import io.github.xerootg.gemstone.motion.LocalTilt
import io.github.xerootg.gemstone.motion.Phase
import io.github.xerootg.gemstone.motion.Settle
import io.github.xerootg.gemstone.motion.rememberArrival
import io.github.xerootg.gemstone.motion.turnInDepth
import io.github.xerootg.gemstone.motion.units
import io.github.xerootg.gemstone.motion.gemContent
import io.github.xerootg.gemstone.motion.HoldTiming
import io.github.xerootg.gemstone.motion.rememberHold
import io.github.xerootg.gemstone.motion.gemHold
import kotlinx.coroutines.launch
import kotlin.math.abs

/** Unclipped bounds in root coordinates; `boundsInRoot` would clip to the screen. */
fun LayoutCoordinates.rootRect(): Rect = Rect(positionInRoot(), size.toSize())

private const val HeaderRestAlpha = 0.4f

/**
 * How far the header sits in front of the page's content, in units (negative depth), so the
 * two separate as the screen turns: about 6 units at the full turn, the other way from parts
 * behind the glass.
 */
private const val HeaderDepth = -64f
private const val HeaderFlightAlpha = 0.6f

/** How much further the header grows when the user goes deeper, and how far it drifts (units). */
private const val HeaderDeepScale = 14f / 6f
private const val HeaderDeepLeft = 176f
private const val HeaderDeepUp = 148f

/**
 * The giant screen title. It is the tapped menu word grown large: on the way in it flies from
 * where that word was, on the way back it returns there. It sits dimmed behind the top of the
 * page, runs off the right edge, and keeps growing and fades away when the user goes deeper.
 */
@Composable
fun GiantHeader(text: String, modifier: Modifier = Modifier) {
    val transition = LocalTransition.current
    val palette = LocalPalette.current
    val tilt = LocalTilt.current
    var rest by remember { mutableStateOf<Rect?>(null) }
    // The word flies only when there is a tapped word to fly from (or back to).
    val flying = transition.phase == Phase.EnterForward || transition.phase == Phase.ExitBack

    BasicText(
        text = text,
        style = GemType.Giant.onCanvas(),
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Visible,
        color = ColorProducer { palette.text },
        modifier = modifier
            .wrapContentWidth(Alignment.Start, unbounded = true)
            .onGloballyPositioned { rest = it.rootRect() }
            .graphicsLayer {
                transformOrigin = TransformOrigin(0f, 0.5f)
                val from = transition.hero?.bounds
                val at = rest
                val width = transition.screenWidthPx
                if (flying && from != null) {
                    if (at == null || at.height == 0f) {
                        alpha = 0f
                        return@graphicsLayer
                    }
                    // 0 at the menu word's place, 1 at rest.
                    val e = if (transition.phase == Phase.EnterForward) {
                        Settle.Standard.transform(transition.heroProgress())
                    } else {
                        1f - Settle.Soft.transform(transition.heroProgress())
                    }
                    val scale = lerp(from.height / at.height, 1f, e)
                    scaleX = scale
                    scaleY = scale
                    translationX = lerp(from.left - at.left, 0f, e)
                    translationY = lerp(from.center.y - at.center.y, 0f, e)
                    alpha = lerp(HeaderFlightAlpha, HeaderRestAlpha, e)
                    // The menu word it flies from is at the glass.
                    turnInDepth(tilt, HeaderDepth * e, width)
                    return@graphicsLayer
                }
                val p = transition.progress()
                when (transition.phase) {
                    Phase.Idle -> alpha = HeaderRestAlpha
                    Phase.EnterForward -> alpha = HeaderRestAlpha * p
                    Phase.ExitBack -> alpha = HeaderRestAlpha * (1f - p)
                    Phase.ExitForward, Phase.EnterBack -> {
                        // 0 at rest, 1 grown and gone. Timed with the page that leaves, which on
                        // a return that fades up late is shorter than this screen's own part.
                        val h = transition.heroProgress()
                        val away = if (transition.phase == Phase.ExitForward) {
                            Settle.Standard.transform(h)
                        } else {
                            1f - Settle.Soft.transform(h)
                        }
                        val scale = lerp(1f, HeaderDeepScale, away)
                        scaleX = scale
                        scaleY = scale
                        translationX = -units(HeaderDeepLeft, width) * away
                        translationY = -units(HeaderDeepUp, width) * away
                        alpha = HeaderRestAlpha * (1f - away)
                    }
                }
                // Growing as the user goes deeper is the word swelling as it fades, not a move in
                // depth, so its shift stays that of its fixed depth.
                turnInDepth(tilt, HeaderDepth, width)
            },
    )
}

/** Where a list page's title slot starts, and where its list starts below that slot (units). */
const val TitleSlotTop = 70f
const val ListTop = 116f

/** Where a twist page's section strip starts (units). */
const val StripTop = 65f

/**
 * Standard page: the giant header behind the top of the screen, content over it. The top strip
 * is the back button. Transparent; the host owns the background. Content starts [contentTop]
 * units down. A plain list page starts its list at [ListTop], clear of the header's lower
 * strokes, and may put one line in the [titleSlot] above it at [TitleSlotTop] (the apps page's
 * search box); twist pages pass 65 to put their section strip there instead. [contentRise] is
 * how far below its place the content starts when the page arrives; a page whose content
 * moves some other way passes its own [contentMotion].
 */
@Composable
fun GemScreen(
    title: String,
    contentTop: Float = ListTop,
    contentRise: Float = 65f,
    contentMotion: Modifier.() -> Modifier = { gemContent(contentRise) },
    titleSlot: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        PageHeader(title)
        // The slot rides in the same column as the content, so both rise in together.
        val top = if (titleSlot != null) minOf(TitleSlotTop, contentTop) else contentTop
        Column(Modifier.fillMaxSize().padding(top = gemUnits(top)).contentMotion()) {
            if (titleSlot != null) Box(Modifier.fillMaxWidth().height(gemUnits(contentTop - top))) { titleSlot() }
            content()
        }
    }
}

/** Where the giant header rests: its left edge and its baseline, in units from the screen's corner. */
private const val HeaderLeft = -35f
private const val HeaderBaseline = 59f

/**
 * The giant header in its resting place, and the strip across the top that goes back. The
 * word's baseline rests just above the title line, so the tops of its letters are cropped by
 * the screen and nothing of it reaches the lines below.
 */
@Composable
fun PageHeader(title: String) {
    val back = LocalBack.current
    GiantHeader(title, Modifier.offset(x = gemUnits(HeaderLeft)).baselineAt(HeaderBaseline))
    Box(
        Modifier.fillMaxWidth().height(gemUnits(65f))
            .clickable(remember { MutableInteractionSource() }, indication = null) { back() },
    )
}

/** A row's [GemRow] leading picture, an app's icon, a cover or an initial, in units square. */
const val RowPicture = 29f

/** The leading picture of a [GemRow] laid out as a picture row, in units square. */
const val RowPictureLarge = 60f

/**
 * A list row: a name, and an optional detail under it, which may be styled text for a line
 * whose parts are dimmed one by one. With a detail the row is at least 64 units tall, the name
 * hanging 8 down and the detail 33 down, and it grows if the detail wraps to more lines; with
 * none it is 48 tall, the name 12 down. A [leading] picture stands before both, centred on the
 * row. A [pictureRow] instead gives the leading picture the room of a person's picture in an
 * inbox: [RowPictureLarge] units square, 8 in and 2 down, with the text from 76 in; such a row is
 * 64 tall whether or not it has a detail, a lone name hanging 18 down, so a list of them keeps
 * one rhythm. The caller sizes its picture to fit.
 *
 * The detail takes [detailLines] lines and is cut at the edge after them. Rows whose detail is
 * a reason or an instruction pass [AllLines], so the whole sentence shows; content such as a
 * notification's text keeps the default, so one long message cannot fill the screen.
 *
 * Nothing changes at the first touch, so scrolling past a row does not flash it; held, the name
 * glows and the detail brightens, then the menu opens. Rows of people and messages pass [quick]
 * and answer sooner. A row that cannot be used is greyed and takes no touch. [clickLabel] tells
 * a screen reader what a tap does where the title alone does not. [description], where given, is
 * what a screen reader says for the whole row in place of its text, for a row whose text reads
 * badly aloud; the tap and the hold stay as they are.
 */
@Composable
fun GemRow(
    title: String,
    modifier: Modifier = Modifier,
    detail: CharSequence? = null,
    detailLines: Int = 2,
    enabled: Boolean = true,
    titleColor: Color = Color.Unspecified,
    onLongClick: (() -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null,
    pictureRow: Boolean = false,
    quick: Boolean = false,
    clickLabel: String? = null,
    description: String? = null,
    onClick: () -> Unit,
) {
    val palette = LocalPalette.current
    val hold = rememberHold(if (quick) GemMotion.SocialHoldSelect else GemMotion.HoldSelect)
    val big = pictureRow && leading != null
    val nameTop = when {
        detail != null -> 8f
        big -> 18f
        else -> 12f
    }
    HoldTiming(if (quick) GemMotion.SocialHoldMenu else GemMotion.HoldMenu) {
        Row(
            modifier
                .fillMaxWidth()
                .heightIn(min = gemUnits(if (detail == null && !big) 48f else 64f))
                .then(description?.let { said(it, clickLabel, onClick, onLongClick, enabled) } ?: Modifier)
                .gemHold(hold, onLongClick, onClick, enabled, onClickLabel = clickLabel)
                .padding(horizontal = gemUnits(8f)),
        ) {
            if (big) {
                Box(Modifier.padding(top = gemUnits(2f)).size(gemUnits(RowPictureLarge)), contentAlignment = Alignment.Center) { leading?.invoke() }
                Spacer(Modifier.width(gemUnits(8f)))
            } else if (leading != null) {
                Box(Modifier.align(Alignment.CenterVertically)) { leading() }
                Spacer(Modifier.width(gemUnits(9f)))
            }
            Box(Modifier.padding(bottom = gemUnits(if (detail == null) 0f else 8f))) {
                RowText(
                    title,
                    GemType.Item,
                    when {
                        !enabled -> palette.faint
                        titleColor != Color.Unspecified -> titleColor
                        else -> palette.text
                    },
                    Modifier.hangFrom(nameTop, GemType.Item),
                    glow = hold::level,
                )
                if (detail != null) {
                    val placed = Modifier.padding(start = gemUnits(1f)).hangFrom(33f, GemType.Detail).brightenWith(hold)
                    when (detail) {
                        is AnnotatedString -> TypeText(detail, GemType.Detail.copy(color = palette.text), placed, detailLines)
                        else -> RowText(detail.toString(), GemType.Detail, palette.text, placed, maxLines = detailLines)
                    }
                }
            }
        }
    }
}

// A row's semantics replaced by [description]: the text under it is dropped, so it is not read
// as well, and the tap and hold the clearing would also drop are given back with their labels.
private fun said(description: String, clickLabel: String?, tap: () -> Unit, hold: (() -> Unit)?, enabled: Boolean) =
    Modifier.clearAndSetSemantics {
        contentDescription = description
        onClick(clickLabel) { tap(); true }
        if (hold != null) onLongClick { hold(); true }
        if (!enabled) disabled()
    }

/** The strip waits while the page comes in, then grows into place from below and to the right. */
private val StripMoves = Moves(
    enterForward = Move(Away(x = 100f, y = 95f, scale = 0.2f), Settle.Standard, delay = 13, frames = 16),
    exitBack = Move(Away(y = 10f, z = 400f), Settle(70), frames = 11),
)

/**
 * The messaging page's strip: it starts much further down and takes longer to grow into place,
 * and coming back to the page it simply appears once the return is over.
 */
val SocialStripMoves = Moves(
    enterForward = Move(Away(x = 87f, y = 175f, scale = 0.2f), Settle.Standard, delay = 13, frames = 26),
    enterBack = Move.AtEnd,
    exitBack = Move(Away(y = 10f, z = 400f), Settle(70), frames = 11),
)

/**
 * Twist navigation: a strip of section names above swipeable pages. The current name sits at
 * the left edge in full colour and the rest trail off to the right, dimmed; [caption] is one
 * small line tucked under them that moves with them. Changing section
 * does not slide whole pages: the old content moves a short way toward the side it leaves by
 * and fades while the new content comes in the same short way from the other side. A page that
 * moves to a section by itself (after a choice in another) passes its own [pager].
 */
@Composable
fun GemPivot(
    tabs: List<String>,
    modifier: Modifier = Modifier,
    stripMoves: Moves = StripMoves,
    caption: String? = null,
    pager: PagerState = rememberPagerState { tabs.size },
    page: @Composable (Int) -> Unit,
) {
    val slideUnits = GemMotion.SectionSlide
    Column(modifier.fillMaxSize()) {
        // One motion layer for the strip and its caption, so they move as one piece. Both stand
        // a little in front of the page, so they show slightly larger and further out than the
        // content plane would put them; the numbers here are where they show. The caption is
        // placed by its baseline below the strip's foot, so it adds nothing to the strip's height.
        Box(Modifier.height(gemUnits(45f)).padding(start = gemUnits(StripLeft)).gemMotion(stripMoves)) {
            PivotStrip(tabs, pager, Modifier.fillMaxHeight())
            if (caption != null) {
                GemText(caption, GemType.Heading, Modifier.padding(start = gemUnits(1f)).baselineAt(CaptionBaseline))
            }
        }
        HorizontalPager(pager, Modifier.weight(1f).padding(top = gemUnits(6f))) { index ->
            Box(
                Modifier.fillMaxSize().graphicsLayer {
                    // Where this page sits, in pages from the one in view.
                    val away = index - pager.currentPage - pager.currentPageOffsetFraction
                    translationX = -away * size.width + away.coerceIn(-1f, 1f) * size.width * slideUnits / 272f
                    alpha = 1f - abs(away).coerceIn(0f, 1f)
                },
            ) { page(index) }
        }
    }
}

// Where the strip's names start and rest, and the caption's baseline, in units within the strip.
private const val StripLeft = 8f
private const val StripBaseline = 32f
private const val CaptionBaseline = 44f

@Composable
private fun PivotStrip(tabs: List<String>, pager: PagerState, modifier: Modifier) {
    val palette = LocalPalette.current
    val scope = rememberCoroutineScope()
    val starts = remember(tabs) { FloatArray(tabs.size) }
    Layout(
        modifier = modifier.fillMaxWidth().graphicsLayer {
            val page = pager.currentPage
            val fraction = pager.currentPageOffsetFraction
            val neighbour = (page + if (fraction >= 0f) 1 else -1).coerceIn(0, tabs.lastIndex)
            translationX = -lerp(starts[page], starts[neighbour], abs(fraction))
        },
        content = {
            tabs.forEachIndexed { index, tab ->
                // Each name takes a touch the strip's full height, though its letters sit by
                // their baseline inside it.
                Box(
                    Modifier.fillMaxHeight().clickable(remember { MutableInteractionSource() }, indication = null) {
                        scope.launch { pager.animateScrollToPage(index, animationSpec = tween(GemMotion.SectionChange, easing = Settle.Soft)) }
                    },
                ) {
                    BasicText(
                        text = tab,
                        modifier = Modifier.baselineAt(StripBaseline),
                        style = GemType.Pivot.onCanvas(),
                        maxLines = 1,
                        softWrap = false,
                        color = ColorProducer {
                            val distance = abs(pager.currentPage + pager.currentPageOffsetFraction - index).coerceIn(0f, 1f)
                            palette.text.copy(alpha = lerp(1f, 0.4f, distance))
                        },
                    )
                }
            }
        },
    ) { measurables, constraints ->
        // Names sit 6 units apart (a little more as they show); the strip is the screen less its inset.
        val gap = (constraints.maxWidth * 6.25f / (272f - StripLeft)).toInt()
        val placeables = measurables.map { it.measure(constraints.copy(minWidth = 0, maxWidth = Constraints.Infinity, minHeight = constraints.maxHeight)) }
        var x = 0
        placeables.forEachIndexed { index, placeable ->
            starts[index] = x.toFloat()
            x += placeable.width + gap
        }
        layout(constraints.maxWidth, constraints.maxHeight) {
            placeables.forEachIndexed { index, placeable -> placeable.place(starts[index].toInt(), 0) }
        }
    }
}

/**
 * One entry of a context menu. [blocked] says why it cannot be used, and how to make it usable.
 * [hold], where given, is what holding the entry does: it opens a further menu about that entry,
 * which [holdLabel] names for screen readers. [live] marks a reason that may change while the
 * menu is open (through [OverlayState.update]), so screen readers read the new one out.
 */
class MenuAction(
    val label: String,
    val blocked: String? = null,
    val hold: (() -> Unit)? = null,
    val holdLabel: String? = null,
    val live: Boolean = false,
    val run: () -> Unit,
)

/** One full-screen overlay at a time: a context menu of actions for the long-pressed thing. */
class OverlayState {
    var title by mutableStateOf("")
        private set
    var actions by mutableStateOf<List<MenuAction>?>(null)
        private set

    // Goes up with every menu shown, so a menu changed in place keeps its panel; see [update].
    var opened by mutableIntStateOf(0)
        private set

    fun show(title: String, actions: List<MenuAction>) {
        this.title = title
        this.actions = actions
        opened++
    }

    /**
     * Changes the open menu's entries in place: the panel stays without arriving again, and each
     * entry keeps its place, so a [MenuAction.live] reason reads as changed rather than new.
     * Does nothing when no menu is open.
     */
    fun update(actions: List<MenuAction>) {
        if (this.actions != null) this.actions = actions
    }

    fun dismiss(): Boolean {
        val open = actions != null
        actions = null
        return open
    }
}

val LocalOverlay = staticCompositionLocalOf { OverlayState() }

/**
 * How much larger than the screen a dimming scrim is drawn. It turns with the screen as a card,
 * and at the full turn the far edge draws up to about 3% nearer the middle; a screen-sized scrim
 * would leave a strip of undimmed content there.
 */
const val ScrimOvershoot = 1.1f

/**
 * Context menu: the screen dims a little and a light panel slides up into place near the top
 * while it unrolls downward.
 */
@Composable
fun GemMenuOverlay(state: OverlayState) {
    val actions = state.actions ?: return
    // A menu opened from another one's entry arrives afresh in its place; one updated stays.
    key(state.opened) { MenuPanel(state, actions) }
}

// The menu's places, in units: where the panel rests, the title's line top within its first 36
// units (its line centred on an 18-unit slot 8 below the panel's top), where an entry's name and
// a blocked entry's reason hang from within the entry, and an entry's least height.
private const val MenuTop = 80f
private const val MenuTitleRoom = 36f
private const val MenuTitleTop = 4.5f
private const val MenuEntryTop = 12f
private const val MenuReasonTop = 30f
private const val MenuEntryHeight = 48f

/**
 * How bright a blocked entry's reason is. The reason is small and light, so it stands brighter
 * than a detail line would, to be read on either panel.
 */
const val ReasonAlpha = 0.8f

@Composable
private fun MenuPanel(state: OverlayState, actions: List<MenuAction>) {
    val palette = LocalPalette.current
    val arrival = rememberArrival()
    val slide = gemUnits(40f)
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                alpha = Settle.Standard.transform(arrival())
                scaleX = ScrimOvershoot
                scaleY = ScrimOvershoot
            }
            // Light enough that the page stays readable behind the panel.
            .background(palette.background.copy(alpha = 0.4f))
            .clickable(remember { MutableInteractionSource() }, indication = null) { state.dismiss() },
    )
    Column(
        Modifier
            // Ends above the navigation bar, so a long menu's last entries are never under it. Only
            // the bottom: on its side the panel still reaches both edges, as the scrim does.
            .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom))
            .padding(top = gemUnits(MenuTop))
            .fillMaxWidth()
            .graphicsLayer {
                val e = Settle.Standard.transform(arrival())
                translationY = slide.toPx() * (1f - e)
                alpha = e
            }
            .drawWithContent {
                val e = Settle.Standard.transform(arrival())
                clipRect(bottom = size.height * e) { this@drawWithContent.drawContent() }
            }
            .lightPanel(palette)
            // On a short screen (a phone on its side) a long menu scrolls inside the panel, so
            // every action can still be reached.
            .verticalScroll(rememberScrollState()),
    ) {
        Box(Modifier.fillMaxWidth().height(gemUnits(MenuTitleRoom))) {
            GemText(
                state.title,
                GemType.MenuTitle,
                Modifier.padding(horizontal = gemUnits(8f)).hangFrom(MenuTitleTop, GemType.MenuTitle),
                color = palette.accentOnText,
            )
        }
        for (action in actions) MenuEntry(action, palette) { state.dismiss() }
    }
}

/**
 * One entry of the menu, 48 units tall, its name hanging 12 down. Pressed, the name dips to 0.2
 * at the touch and comes back over seven frames; nothing is drawn behind it. An entry that cannot
 * be used stays where it is, greyed, its reason hanging at a fixed place under the name so every
 * name keeps the same place in its entry; the entry grows below to hold the reason.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MenuEntry(action: MenuAction, palette: GemPalette, dismiss: () -> Unit) {
    val usable = action.blocked == null
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val dip = remember { Animatable(0f) }
    LaunchedEffect(pressed) {
        if (pressed) dip.snapTo(1f) else dip.animateTo(0f, tween(GemMotion.frames(7), easing = LinearEasing))
    }
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(min = gemUnits(MenuEntryHeight))
            .combinedClickable(
                interactionSource = source,
                indication = null,
                enabled = usable,
                onLongClickLabel = action.holdLabel,
                onLongClick = action.hold,
            ) {
                dismiss()
                action.run()
            }
            .padding(horizontal = gemUnits(8f)),
    ) {
        GemText(
            action.label,
            GemType.MenuEntry,
            Modifier.hangFrom(MenuEntryTop, GemType.MenuEntry).graphicsLayer { alpha = 1f - 0.8f * dip.value },
            color = palette.background.copy(alpha = if (usable) 1f else 0.4f),
        )
        if (action.blocked != null) {
            GemText(
                action.blocked,
                GemType.Sub,
                // Only a reason that may change while the menu is open is a live region, so the
                // rest are read once, as the menu opens.
                Modifier.hangFrom(MenuReasonTop, GemType.Sub).padding(bottom = gemUnits(8f)).then(
                    if (action.live) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier,
                ),
                color = palette.background.copy(alpha = ReasonAlpha),
                maxLines = AllLines,
            )
        }
    }
}
