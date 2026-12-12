package io.github.xerootg.gemstone.ui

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
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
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
import io.github.xerootg.gemstone.motion.LocalBack
import io.github.xerootg.gemstone.motion.GemMotion
import io.github.xerootg.gemstone.motion.LocalTransition
import io.github.xerootg.gemstone.motion.LocalTilt
import io.github.xerootg.gemstone.motion.Phase
import io.github.xerootg.gemstone.motion.Settle
import io.github.xerootg.gemstone.motion.rememberArrival
import io.github.xerootg.gemstone.motion.turnInDepth
import io.github.xerootg.gemstone.motion.units
import io.github.xerootg.gemstone.motion.Moves
import io.github.xerootg.gemstone.motion.LocalContentLayer
import io.github.xerootg.gemstone.motion.gemContent
import io.github.xerootg.gemstone.motion.rememberContentLayer
import io.github.xerootg.gemstone.motion.HoldTiming
import io.github.xerootg.gemstone.motion.HoldState
import io.github.xerootg.gemstone.motion.canvasPx
import io.github.xerootg.gemstone.motion.rememberHold
import io.github.xerootg.gemstone.motion.gemHold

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

/** The size of the word the header grows from when no word was tapped: 20 points, 40 sp on the ramp. */
private const val OriginSp = 40f

/** How far down the screen the middle of that word is (units). */
private const val OriginDown = 190f

/**
 * Where the header grows from when nothing tapped gives it a word to grow from: a small word at
 * the left edge, low on the screen, for a header at rest in [rest] on a screen [screenWidthPx]
 * wide. Only its left edge, height and middle are used.
 */
internal fun defaultHeaderOrigin(rest: Rect, screenWidthPx: Float): Rect {
    val height = rest.height * OriginSp / GemType.Giant.fontSize.value
    val middle = canvasPx(OriginDown, screenWidthPx)
    return Rect(0f, middle - height / 2f, rest.width * height / rest.height, middle + height / 2f)
}

/** The header's opacity [base], lifted toward full as its press lights it ([lit] 0..1). */
internal fun headerAlpha(base: Float, lit: Float): Float = lerp(base, 1f, lit.coerceIn(0f, 1f))

/**
 * The giant screen title. It is the tapped word grown large: on the way in it grows from where
 * that word was, on the way back it returns there; with no tapped word it grows from a small word
 * low at the left edge and shrinks back to it. It sits dimmed behind the top of the page, runs off
 * the right edge, and keeps growing and fades away when the user goes deeper. Held through
 * [press], as the back button it is, it lights to full.
 */
@Composable
fun GiantHeader(text: String, modifier: Modifier = Modifier, press: HoldState? = null) {
    val transition = LocalTransition.current
    val palette = LocalPalette.current
    val tilt = LocalTilt.current
    var rest by remember { mutableStateOf<Rect?>(null) }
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
                val at = rest
                val width = transition.screenWidthPx
                val lit = press?.level ?: 0f
                if (flying) {
                    if (at == null || at.height == 0f) {
                        alpha = 0f
                        return@graphicsLayer
                    }
                    val from = transition.hero?.bounds ?: defaultHeaderOrigin(at, width)
                    // 0 at the tapped word's place, 1 at rest.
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
                    // A press that sent the page back is still dimming as the word returns.
                    alpha = headerAlpha(lerp(HeaderFlightAlpha, HeaderRestAlpha, e), lit)
                    // The word it grows from is at the glass.
                    turnInDepth(tilt, HeaderDepth * e, width)
                    return@graphicsLayer
                }
                if (transition.phase == Phase.Idle) {
                    alpha = headerAlpha(HeaderRestAlpha, lit)
                } else {
                    // Going deeper or coming back from deeper: 0 at rest, 1 grown and gone. Timed
                    // with the page that leaves, which on a return that fades up late is shorter
                    // than this screen's own part.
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
 * search box); twist pages pass 65 to put their section strip there instead. The content moves
 * as the screen's kind declares (see [gemContent]); a page whose content moves differently for
 * the section in view passes [adjustContent], which is read as the content is drawn. A twist in
 * the content takes that move onto its sections alone, so its strip moves on its own. Lists on
 * the page start at its list line (see [listLineFor] and [GemList]).
 */
@Composable
fun GemScreen(
    title: String,
    contentTop: Float = ListTop,
    adjustContent: (Moves) -> Moves = { it },
    titleSlot: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        PageHeader(title)
        // The slot rides in the same column as the content, so both rise in together.
        val top = if (titleSlot != null) minOf(TitleSlotTop, contentTop) else contentTop
        val layer = rememberContentLayer(adjustContent)
        Column(Modifier.fillMaxSize().padding(top = gemUnits(top)).gemContent(layer)) {
            CompositionLocalProvider(
                LocalContentLayer provides layer,
                LocalContentStart provides contentTop,
                LocalListLine provides listLineFor(contentTop),
            ) {
                if (titleSlot != null) Box(Modifier.fillMaxWidth().height(gemUnits(contentTop - top))) { titleSlot() }
                content()
            }
        }
    }
}

/**
 * Where the lists of a page whose content starts at [contentTop] start, in units: a page that
 * starts its content at the strip's height holds a twist, whose sections start at [ListTop] under
 * the strip, and anything shown there in the twist's place (a row asking for access, a loading
 * line) lays out from that line too; any other page's lists start where its content does.
 */
fun listLineFor(contentTop: Float): Float = if (contentTop == StripTop) ListTop else contentTop

/** Where the giant header rests: its left edge and its baseline, in units from the screen's corner. */
private const val HeaderLeft = -35f
private const val HeaderBaseline = 59f

/**
 * The giant header in its resting place, and the strip across the top that goes back. The
 * word's baseline rests just above the title line, so the tops of its letters are cropped by
 * the screen and nothing of it reaches the lines below. Holding the strip lights the word, so a
 * back press is seen before the page moves.
 */
@Composable
fun PageHeader(title: String) {
    val back = LocalBack.current
    val press = rememberHold(GemMotion.HeaderHold, GemMotion.HeaderSettle)
    GiantHeader(title, Modifier.offset(x = gemUnits(HeaderLeft)).baselineAt(HeaderBaseline), press)
    // The strip has no text of its own, so a screen reader is told what it is.
    Box(
        Modifier
            .fillMaxWidth()
            .height(gemUnits(65f))
            .semantics { contentDescription = "back" }
            .gemHold(press, onLongClick = null, onClick = back, role = Role.Button),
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
 * a screen reader what a tap does where the title alone does not. [tone] dims or greys the title;
 * it never takes the accent. A row of a picker where several may be on at once passes [checked]:
 * its title dims while off and a screen reader hears a check box. [description], where given, is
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
    tone: TitleTone = TitleTone.Full,
    checked: Boolean? = null,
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
                .then(if (checked != null) Modifier.chosen(checked) else Modifier)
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
                        else -> when (tone) {
                            TitleTone.Full -> palette.text.copy(alpha = checked?.let(::chosenAlpha) ?: 1f)
                            TitleTone.Dim -> palette.dim
                            TitleTone.Greyed -> palette.faint
                        }
                    },
                    Modifier.hangFrom(nameTop, GemType.Item),
                    glow = hold::level,
                )
                if (detail != null) {
                    val placed = Modifier.padding(start = gemUnits(1f)).hangFrom(33f, GemType.Detail).brightenWith(hold)
                    // A line marked as waiting, such as an action still sending, counts its dots.
                    val stem = waitingStem(detail)
                    when {
                        stem != null -> TypeText(rememberDotted(stem), GemType.Detail.copy(color = palette.text), placed.heardAsWords(detail), detailLines)
                        detail is AnnotatedString -> TypeText(detail, GemType.Detail.copy(color = palette.text), placed, detailLines)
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

/**
 * One entry of a context menu. [blocked] says why it cannot be used, and how to make it usable.
 * [hold], where given, is what holding the entry does: it opens a further menu about that entry,
 * which [holdLabel] names for screen readers. [live] marks a reason that may change while the
 * menu is open (through [OverlayState.update]), so screen readers read the new one out. [info]
 * marks an entry that is only a line to read, never a thing to tap: it is drawn greyed with its
 * [blocked] text as any unusable entry is, but read out as one plain line, not as a disabled button.
 */
class MenuAction(
    val label: String,
    val blocked: String? = null,
    val hold: (() -> Unit)? = null,
    val holdLabel: String? = null,
    val live: Boolean = false,
    val info: Boolean = false,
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
                color = palette.background,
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
    val usable = action.blocked == null && !action.info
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
            .then(
                if (action.info) {
                    Modifier.clearAndSetSemantics { contentDescription = listOfNotNull(action.label, action.blocked).joinToString(": ") }
                } else {
                    Modifier.combinedClickable(
                        interactionSource = source,
                        indication = null,
                        enabled = usable,
                        onLongClickLabel = action.holdLabel,
                        onLongClick = action.hold,
                    ) {
                        dismiss()
                        action.run()
                    }
                },
            )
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
