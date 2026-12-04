package io.github.xerootg.zunelauncher.ui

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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.util.lerp
import io.github.xerootg.zunelauncher.motion.LocalBack
import io.github.xerootg.zunelauncher.motion.LocalTransition
import io.github.xerootg.zunelauncher.motion.Phase
import io.github.xerootg.zunelauncher.motion.Settle
import io.github.xerootg.zunelauncher.motion.rememberArrival
import io.github.xerootg.zunelauncher.motion.units
import io.github.xerootg.zunelauncher.motion.zuneContent
import io.github.xerootg.zunelauncher.motion.zuneItem
import io.github.xerootg.zunelauncher.motion.zunePress
import kotlinx.coroutines.launch
import kotlin.math.abs

/** Unclipped bounds in root coordinates; `boundsInRoot` would clip to the screen. */
fun LayoutCoordinates.rootRect(): Rect = Rect(positionInRoot(), size.toSize())

private const val HeaderRestAlpha = 0.4f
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
    var rest by remember { mutableStateOf<Rect?>(null) }
    val flying = transition.hero != null && (transition.phase == Phase.EnterForward || transition.phase == Phase.ExitBack)

    BasicText(
        text = text,
        style = ZuneType.Giant,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Visible,
        color = ColorProducer { palette.text },
        modifier = modifier
            .wrapContentWidth(Alignment.Start, unbounded = true)
            .onGloballyPositioned { rest = it.rootRect() }
            .graphicsLayer {
                transformOrigin = TransformOrigin(0f, 0.5f)
                val hero = transition.hero
                val at = rest
                val width = transition.screenWidthPx
                if (flying && hero != null) {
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
                    val scale = lerp(hero.bounds.height / at.height, 1f, e)
                    scaleX = scale
                    scaleY = scale
                    translationX = lerp(hero.bounds.left - at.left, 0f, e)
                    translationY = lerp(hero.bounds.center.y - at.center.y, 0f, e)
                    alpha = lerp(HeaderFlightAlpha, HeaderRestAlpha, e)
                    return@graphicsLayer
                }
                val p = transition.progress()
                when (transition.phase) {
                    Phase.Idle -> alpha = HeaderRestAlpha
                    Phase.EnterForward -> alpha = HeaderRestAlpha * p
                    Phase.ExitBack -> alpha = HeaderRestAlpha * (1f - p)
                    Phase.ExitForward, Phase.EnterBack -> {
                        // 0 at rest, 1 grown and gone.
                        val away = if (transition.phase == Phase.ExitForward) {
                            Settle.Standard.transform(p)
                        } else {
                            1f - Settle.Soft.transform(p)
                        }
                        val scale = lerp(1f, HeaderDeepScale, away)
                        scaleX = scale
                        scaleY = scale
                        translationX = -units(HeaderDeepLeft, width) * away
                        translationY = -units(HeaderDeepUp, width) * away
                        alpha = HeaderRestAlpha * (1f - away)
                    }
                }
            },
    )
}

/**
 * Standard page: the giant header behind the top of the screen, content over it. The top strip
 * is the back button. Transparent; the host owns the background.
 */
@Composable
fun ZuneScreen(title: String, content: @Composable ColumnScope.() -> Unit) {
    val back = LocalBack.current
    // The word's baseline rests just above where the content starts, so its top is cropped by the screen.
    val baseline = with(LocalDensity.current) { (ZuneType.Giant.lineHeight * 0.8f).toDp() }
    Box(Modifier.fillMaxSize()) {
        GiantHeader(title, Modifier.offset(x = zuneUnits(-24f), y = zuneUnits(58f) - baseline))
        Box(
            Modifier.fillMaxWidth().height(zuneUnits(65f))
                .clickable(remember { MutableInteractionSource() }, indication = null) { back() },
        )
        Column(Modifier.fillMaxSize().padding(top = zuneUnits(70f)).zuneContent(), content = content)
    }
}

/** Small uppercase section label in the accent colour. */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    ZuneText(text.uppercase(), ZuneType.Label, modifier, color = LocalPalette.current.accent)
}

/** A list row: one line of primary text and an optional detail line. */
@Composable
fun ZuneRow(
    title: String,
    modifier: Modifier = Modifier,
    detail: String? = null,
    enabled: Boolean = true,
    titleColor: Color = Color.Unspecified,
    onLongClick: (() -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    val palette = LocalPalette.current
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = zuneUnits(48f))
            .zunePress(enabled = enabled, highlight = palette.text, onLongClick = onLongClick, onClick = onClick)
            .padding(horizontal = zuneUnits(8f), vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.size(14.dp))
        }
        Column {
            ZuneText(
                title,
                ZuneType.Item,
                color = when {
                    !enabled -> palette.faint
                    titleColor != Color.Unspecified -> titleColor
                    else -> palette.text
                },
            )
            if (detail != null) ZuneText(detail, ZuneType.Detail, color = palette.text.copy(alpha = 0.6f), maxLines = 2)
        }
    }
}

/** Square accent tile with a letter in its lower left: list group headers and the letter picker. */
@Composable
fun LetterTile(letter: String, modifier: Modifier = Modifier, active: Boolean = true, size: Dp = 56.dp) {
    val palette = LocalPalette.current
    Box(
        modifier.size(size).background(if (active) palette.accent else palette.faint),
        contentAlignment = Alignment.BottomStart,
    ) {
        ZuneText(
            letter,
            if (size > 72.dp) ZuneType.Tile else ZuneType.Item,
            Modifier.padding(start = size * 0.1f, bottom = size * 0.04f),
            color = if (active) Color.White else palette.dim,
        )
    }
}

/**
 * Twist navigation: a strip of section names above swipeable pages. The current name sits at
 * the left edge in full colour and the rest trail off to the right, dimmed.
 */
@Composable
fun ZunePivot(tabs: List<String>, modifier: Modifier = Modifier, page: @Composable (Int) -> Unit) {
    val pager = rememberPagerState { tabs.size }
    Column(modifier.fillMaxSize()) {
        PivotStrip(tabs, pager, Modifier.padding(start = zuneUnits(14f), top = zuneUnits(6f), bottom = zuneUnits(10f)))
        HorizontalPager(pager, Modifier.weight(1f)) { page(it) }
    }
}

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
                BasicText(
                    text = tab.uppercase(),
                    style = ZuneType.Label,
                    maxLines = 1,
                    softWrap = false,
                    color = ColorProducer {
                        val distance = abs(pager.currentPage + pager.currentPageOffsetFraction - index).coerceIn(0f, 1f)
                        lerp(palette.text, palette.dim, distance)
                    },
                    modifier = Modifier.clickable(remember { MutableInteractionSource() }, indication = null) {
                        scope.launch { pager.animateScrollToPage(index) }
                    },
                )
            }
        },
    ) { measurables, constraints ->
        val gap = 22.dp.roundToPx()
        val placeables = measurables.map { it.measure(constraints.copy(minWidth = 0, maxWidth = Constraints.Infinity)) }
        var x = 0
        placeables.forEachIndexed { index, placeable ->
            starts[index] = x.toFloat()
            x += placeable.width + gap
        }
        layout(constraints.maxWidth, placeables.maxOfOrNull { it.height } ?: 0) {
            placeables.forEachIndexed { index, placeable -> placeable.place(starts[index].toInt(), 0) }
        }
    }
}

class MenuAction(val label: String, val run: () -> Unit)

/** One full-screen overlay at a time: a context menu of actions for the long-pressed thing. */
class OverlayState {
    var title by mutableStateOf("")
        private set
    var actions by mutableStateOf<List<MenuAction>?>(null)
        private set

    fun show(title: String, actions: List<MenuAction>) {
        this.title = title
        this.actions = actions
    }

    fun dismiss(): Boolean {
        val open = actions != null
        actions = null
        return open
    }
}

val LocalOverlay = staticCompositionLocalOf { OverlayState() }

/**
 * Context menu: the screen dims and a light panel slides up into place near the top while it
 * unrolls downward.
 */
@Composable
fun ZuneMenuOverlay(state: OverlayState) {
    val actions = state.actions ?: return
    val palette = LocalPalette.current
    val arrival = rememberArrival()
    val slide = zuneUnits(40f)
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = Settle.Standard.transform(arrival()) }
            .background(palette.background.copy(alpha = 0.8f))
            .clickable(remember { MutableInteractionSource() }, indication = null) { state.dismiss() },
    )
    Column(
        Modifier
            .padding(top = zuneUnits(80f))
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
            .background(palette.text)
            .padding(vertical = 10.dp),
    ) {
        ZuneText(
            state.title.uppercase(),
            ZuneType.Sub,
            Modifier.padding(horizontal = zuneUnits(8f), vertical = 6.dp),
            color = palette.accent,
        )
        for (action in actions) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(zuneUnits(48f))
                    .zunePress(highlight = palette.background) {
                        state.dismiss()
                        action.run()
                    }
                    .padding(horizontal = zuneUnits(8f)),
                contentAlignment = Alignment.CenterStart,
            ) {
                ZuneText(action.label, ZuneType.Action, color = palette.background)
            }
        }
    }
}
