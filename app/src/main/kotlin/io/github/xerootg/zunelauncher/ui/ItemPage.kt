package io.github.xerootg.zunelauncher.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.tappableElement
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.util.lerp
import io.github.xerootg.zunelauncher.motion.Away
import io.github.xerootg.zunelauncher.motion.LocalTransition
import io.github.xerootg.zunelauncher.motion.Move
import io.github.xerootg.zunelauncher.motion.Moves
import io.github.xerootg.zunelauncher.motion.Phase
import io.github.xerootg.zunelauncher.motion.Settle
import io.github.xerootg.zunelauncher.motion.units
import io.github.xerootg.zunelauncher.motion.zuneMotion

// An item page's parts arrive together from small, low and to the right, deep in the screen.
// Going back they shrink a little and drop away fast; coming back to the page the list settles
// from in front while the title waits for the end.
private val ItemExitBack = Move(Away(x = 20f, y = 10f, z = 50f, scale = 0.9f), Settle.Hard, frames = 10)

private val TitleMoves = Moves(
    enterForward = Move(Away(x = 192f, y = 220f, z = 600f, scale = 0.4f), Settle.Standard),
    exitForward = Move.Vanish,
    enterBack = Move.AtEnd,
    exitBack = ItemExitBack,
)

private val BodyMoves = Moves(
    enterForward = Move(Away(x = 192f, y = 120f, z = 600f, scale = 0.4f), Settle.Standard),
    exitForward = Move(Away(z = -300f), Settle.Soft),
    enterBack = Move(Away(z = -200f), Settle.Soft),
    exitBack = ItemExitBack,
)

/**
 * How an item page sets its title: [Standard] in bold on one line with room for a second line
 * under it, or larger and lighter on its own, wrapping to a second line and then scrolling
 * sideways (see [WrapLines]): [Episode], over a list that starts lower to give it room, and
 * [Book], four units higher over a list that starts where a standard page's does. [top] is where
 * the title's first line hangs from and [listTop] where the scrolling part starts, in units;
 * neither moves with what the title holds.
 */
enum class ItemTitle(val top: Float, val listTop: Float) {
    Standard(70f, ListTop),
    Episode(68f, 132f),
    Book(64f, ListTop),
}

/** Where a [ItemTitle.Standard] page's second line hangs from, in units. */
private const val SecondTop = 92f

/** The larger title's look, and the step between its two lines, in units. */
private val LongTitle = ZuneType.Big.copy(shadow = Shaded)
private const val LongTitlePitch = 30f

/** Blank units after a page's last line, so it can scroll up clear of the bottom edge. */
const val RunOut = 64f

/**
 * How far the foot of a list keeps clear of the bottom of the screen: the navigation bar's
 * height, or that of a taller bar the system reports only as tappable, whichever is more.
 */
@Composable
fun listFoot(): Dp {
    val density = LocalDensity.current
    val bottom = maxOf(WindowInsets.navigationBars.getBottom(density), WindowInsets.tappableElement.getBottom(density))
    return with(density) { bottom.toDp() }
}

/**
 * A page about one thing (an album, a genre): the giant header, a bold title line and an
 * optional second line, then a list that may start with a toolbar. [picture] becomes a large
 * faint picture behind the top of the page. [look] sets how the title stands; only a
 * [ItemTitle.Standard] title has a second line, and only it is cut at the screen's edge when too
 * long; [titleStyle] lets a page set its standard title a size smaller. The title and second line
 * start 8 units in and run to the edge.
 */
@Composable
fun ZuneItemPage(
    header: String,
    title: String,
    subtitle: String?,
    picture: (@Composable () -> Unit)? = null,
    look: ItemTitle = ItemTitle.Standard,
    titleStyle: TextStyle = ZuneType.Title,
    content: LazyListScope.() -> Unit,
) {
    val palette = LocalPalette.current
    val bottom = listFoot()
    val inset = Modifier.padding(start = zuneUnits(8f))
    Box(Modifier.fillMaxSize()) {
        if (picture != null) HeaderPicture(content = picture)
        PageHeader(header)
        if (look == ItemTitle.Standard) {
            ZuneText(title, titleStyle, inset.hangFrom(look.top, titleStyle).zuneMotion(TitleMoves))
        } else {
            // Measured in the width it is drawn in, whatever side inset the page has.
            BoxWithConstraints(inset.zuneMotion(TitleMoves)) {
                val lines = rememberWrapLines(title, LongTitle, maxWidth, maxLines = 2)
                val first = TypeRule.baselineBelow(look.top, LongTitle.fontSize.value)
                WrapScrollText(lines, title, LongTitle, palette.text, first, LongTitlePitch)
            }
        }
        if (subtitle != null && look == ItemTitle.Standard) {
            ZuneText(
                subtitle,
                ZuneType.Second,
                inset.hangFrom(SecondTop, ZuneType.Second).zuneMotion(TitleMoves),
                color = palette.text.copy(alpha = 0.6f),
            )
        }
        val list = rememberLazyListState()
        LazyColumn(
            Modifier.fillMaxSize().padding(top = zuneUnits(look.listTop)).zuneMotion(BodyMoves).scrollBar(list),
            list,
            contentPadding = PaddingValues(top = zuneUnits(16f), bottom = bottom + zuneUnits(RunOut)),
            content = content,
        )
    }
}

/**
 * The look of the lines under an item page's toolbar (when or who, how long, notes): semibold,
 * with a shadow, since the page's picture may stand behind them.
 */
val ItemInfo = ZuneType.Message.copy(shadow = Shaded)

/** The lines under an item page's toolbar, 8 units in and running to the screen's edge, each placed by [ItemInfoLine]. */
@Composable
fun ItemInfoBlock(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier.fillMaxWidth().padding(start = zuneUnits(8f))) { content() }
}

/** One line of [ItemInfo] hung from [top] units, [faint] for the dimmed one; an empty one leaves its place empty. */
@Composable
fun ItemInfoLine(text: String, top: Float, faint: Boolean = false) {
    if (text.isEmpty()) return
    val colour = LocalPalette.current.text.let { if (faint) it.copy(alpha = 0.6f) else it }
    ZuneText(text, ItemInfo, Modifier.hangFrom(top, ItemInfo), color = colour)
}

/** One toolbar button. [description] is read out by screen readers. */
class ToolbarAction(val icon: ZuneIcon, val description: String, val enabled: Boolean = true, val run: () -> Unit)

/** The row of round buttons at the top of a list, and the gap of [gap] units that follows it. */
@Composable
fun ZuneToolbar(actions: List<ToolbarAction>, modifier: Modifier = Modifier, gap: Float = 29f) {
    Column(modifier) {
        // Three 100-unit cells are wider than the canvas: measure unbounded so the last is not
        // squeezed into what is left.
        Row(Modifier.wrapContentWidth(Alignment.Start, unbounded = true).offset(x = zuneUnits(-14f))) {
            for (action in actions) {
                RoundButton(action.icon, RoundSpec.Toolbar, enabled = action.enabled, description = action.description, onClick = action.run)
            }
        }
        Spacer(Modifier.height(zuneUnits(gap)))
    }
}

private class RestHolder(var rect: Rect? = null)

/**
 * The header picture's size and where its bottom edge rests, in units. It stands a little in
 * front of the page with the header word, so it shows that much larger, and its edge ends just
 * above the title line.
 */
private const val PictureSize = 315f
private const val PictureBottom = 64.4f
private const val PictureContent = 295f
private const val PictureRestAlpha = 0.4f
private const val PictureDeepScale = 2.6f
private const val PictureDeepRise = 148f

/**
 * The large faint picture behind an item page's header: a square wider than the screen whose
 * bottom edge shows under the top of the screen. Its content is drawn for a 295-unit square
 * and scaled up to fill it. It grows out of the tapped picture (or, when
 * none was tapped, a small square at the middle left, [startLeft] units in), and when the user goes deeper it keeps
 * growing, rises out of the top and fades.
 */
@Composable
fun HeaderPicture(startLeft: Float = 40f, content: @Composable () -> Unit) {
    val transition = LocalTransition.current
    val rest = remember { RestHolder() }
    Box(
        Modifier
            .offset(y = zuneUnits(PictureBottom - PictureSize))
            // Wider than the screen: required, or the screen's width would clamp it. Its
            // overhang is shared equally to either side.
            .requiredSize(zuneUnits(PictureSize))
            .onGloballyPositioned { rest.rect = it.rootRect() }
            .graphicsLayer {
                val width = transition.screenWidthPx
                val at = rest.rect
                when (transition.phase) {
                    Phase.Idle -> alpha = PictureRestAlpha
                    Phase.EnterForward, Phase.ExitBack -> {
                        if (at == null || at.width == 0f) {
                            alpha = 0f
                            return@graphicsLayer
                        }
                        val from = transition.hero?.picture
                            ?: Rect(Offset(units(startLeft, width), units(200f, width)), Size(units(80f, width), units(80f, width)))
                        // 0 at the tapped picture, 1 at rest.
                        val e = if (transition.phase == Phase.EnterForward) {
                            Settle.Soft.transform(transition.heroProgress())
                        } else {
                            1f - Settle.Soft.transform(transition.heroProgress())
                        }
                        transformOrigin = TransformOrigin(0f, 0f)
                        val scale = lerp(from.width / at.width, 1f, e)
                        scaleX = scale
                        scaleY = scale
                        translationX = lerp(from.left - at.left, 0f, e)
                        translationY = lerp(from.top - at.top, 0f, e)
                        alpha = lerp(1f, PictureRestAlpha, e)
                    }
                    Phase.ExitForward, Phase.EnterBack -> {
                        val p = transition.progress()
                        // 0 at rest, 1 grown and gone.
                        val away = if (transition.phase == Phase.ExitForward) Settle.Standard.transform(p) else 1f - Settle.Soft.transform(p)
                        val scale = lerp(1f, PictureDeepScale, away)
                        scaleX = scale
                        scaleY = scale
                        translationY = -units(PictureDeepRise, width) * away
                        alpha = PictureRestAlpha * (1f - away)
                    }
                }
            }
            .clipToBounds(),
        // Centred, so scaling the smaller content about its own middle fills the square edge to edge.
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.requiredSize(zuneUnits(PictureContent)).graphicsLayer {
                scaleX = PictureSize / PictureContent
                scaleY = PictureSize / PictureContent
            },
        ) { content() }
    }
}
