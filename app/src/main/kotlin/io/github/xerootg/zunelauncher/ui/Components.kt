package io.github.xerootg.zunelauncher.ui

import androidx.compose.animation.core.FastOutSlowInEasing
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.util.lerp
import io.github.xerootg.zunelauncher.motion.LocalBack
import io.github.xerootg.zunelauncher.motion.LocalTransition
import io.github.xerootg.zunelauncher.motion.Phase
import io.github.xerootg.zunelauncher.motion.ZuneMotion
import io.github.xerootg.zunelauncher.motion.rememberArrival
import io.github.xerootg.zunelauncher.motion.staggered
import io.github.xerootg.zunelauncher.motion.zuneItem
import io.github.xerootg.zunelauncher.motion.zunePress
import kotlinx.coroutines.launch
import kotlin.math.abs

/** Unclipped bounds in root coordinates; `boundsInRoot` would clip to the screen. */
fun LayoutCoordinates.rootRect(): Rect = Rect(positionInRoot(), size.toSize())

/**
 * The giant, cropped screen title. It is the tapped menu word grown large: on the way in it
 * flies from where that word was, on the way back it returns there. Tapping it goes back.
 */
@Composable
fun GiantHeader(text: String, modifier: Modifier = Modifier) {
    val transition = LocalTransition.current
    val palette = LocalPalette.current
    val back = LocalBack.current
    var own by remember { mutableStateOf<Rect?>(null) }

    // 0 at the menu word's place, 1 at rest.
    fun flight(): Float {
        val c = transition.clock()
        return when (transition.phase) {
            Phase.EnterForward -> ZuneMotion.Arrive.transform(c)
            Phase.ExitBack -> 1f - FastOutSlowInEasing.transform(c)
            else -> 1f
        }
    }
    val flying = transition.hero != null && (transition.phase == Phase.EnterForward || transition.phase == Phase.ExitBack)

    BasicText(
        text = text,
        style = ZuneType.Giant,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Visible,
        color = ColorProducer { if (flying) lerp(palette.text, palette.faint, flight()) else palette.faint },
        modifier = modifier
            .wrapContentWidth(Alignment.Start, unbounded = true)
            .onGloballyPositioned { own = it.rootRect() }
            .graphicsLayer {
                val hero = transition.hero
                val rest = own
                if (flying && hero != null) {
                    if (rest == null || rest.height == 0f) {
                        alpha = 0f
                        return@graphicsLayer
                    }
                    val e = flight()
                    transformOrigin = TransformOrigin(0f, 0f)
                    val scale = lerp(hero.bounds.height / rest.height, 1f, e)
                    scaleX = scale
                    scaleY = scale
                    translationX = lerp(hero.bounds.left - rest.left, 0f, e)
                    translationY = lerp(hero.bounds.top - rest.top, 0f, e)
                } else {
                    val p = transition.progress()
                    when (transition.phase) {
                        Phase.EnterForward, Phase.EnterBack -> {
                            alpha = p
                            translationY = (1f - ZuneMotion.Arrive.transform(p)) * -60.dp.toPx()
                        }
                        Phase.ExitForward, Phase.ExitBack -> {
                            alpha = 1f - p
                            translationY = ZuneMotion.Leave.transform(p) * -60.dp.toPx()
                        }
                        Phase.Idle -> Unit
                    }
                }
            }
            .clickable(remember { MutableInteractionSource() }, indication = null) { back() },
    )
}

/** Standard page: giant cropped header, content below it. Transparent; the host owns the background. */
@Composable
fun ZuneScreen(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxWidth().height(132.dp)) {
            GiantHeader(title, Modifier.offset(x = 10.dp, y = (-34).dp))
        }
        content()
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
    onLongClick: (() -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    val palette = LocalPalette.current
    Row(
        modifier
            .fillMaxWidth()
            .zunePress(enabled = enabled, onLongClick = onLongClick, onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.size(16.dp))
        }
        Column {
            ZuneText(title, ZuneType.Item, color = if (enabled) palette.text else palette.faint)
            if (detail != null) ZuneText(detail, ZuneType.Detail, color = palette.dim, maxLines = 2)
        }
    }
}

/** Square accent tile with a letter: list group headers and the jump list. */
@Composable
fun LetterTile(letter: String, modifier: Modifier = Modifier, active: Boolean = true) {
    val palette = LocalPalette.current
    Box(
        modifier.size(48.dp).background(if (active) palette.accent else palette.faint),
        contentAlignment = Alignment.BottomStart,
    ) {
        ZuneText(
            letter,
            ZuneType.Item,
            Modifier.padding(start = 6.dp, bottom = 1.dp),
            color = if (active) androidx.compose.ui.graphics.Color.White else palette.dim,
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
        PivotStrip(tabs, pager, Modifier.padding(start = 24.dp, bottom = 10.dp).zuneItem(0))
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
                    style = ZuneType.Label.copy(fontSize = ZuneType.Label.fontSize * 1.25f),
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
        val placeables = measurables.map { it.measure(constraints.copy(minWidth = 0, maxWidth = androidx.compose.ui.unit.Constraints.Infinity)) }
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

/** Staggered arrival for overlay content, driven by [rememberArrival]. */
fun Modifier.zuneArrive(progress: () -> Float, slot: Int): Modifier = graphicsLayer {
    val local = staggered(progress(), slot)
    val e = ZuneMotion.Arrive.transform(local)
    translationX = (1f - e) * 160.dp.toPx()
    alpha = (local * 2.5f).coerceAtMost(1f)
}

@Composable
fun ZuneMenuOverlay(state: OverlayState) {
    val actions = state.actions ?: return
    val palette = LocalPalette.current
    val arrival = rememberArrival()
    Box(
        Modifier
            .fillMaxSize()
            .background(palette.background.copy(alpha = 0.95f))
            .clickable(remember { MutableInteractionSource() }, indication = null) { state.dismiss() }
            .statusBarsPadding()
            .padding(start = 24.dp, top = 96.dp, end = 24.dp),
    ) {
        Column {
            SectionLabel(state.title, Modifier.zuneArrive(arrival, 0))
            Spacer(Modifier.height(18.dp))
            actions.forEachIndexed { index, action ->
                ZuneText(
                    action.label,
                    ZuneType.Title,
                    Modifier
                        .zuneArrive(arrival, index + 1)
                        .zunePress {
                            state.dismiss()
                            action.run()
                        }
                        .padding(vertical = 10.dp),
                )
            }
        }
    }
}
