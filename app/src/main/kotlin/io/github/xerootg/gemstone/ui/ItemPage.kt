package io.github.xerootg.gemstone.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.util.lerp
import io.github.xerootg.gemstone.motion.LocalTransition
import io.github.xerootg.gemstone.motion.Phase
import io.github.xerootg.gemstone.motion.Settle
import io.github.xerootg.gemstone.motion.units
import io.github.xerootg.gemstone.motion.gemContent
import io.github.xerootg.gemstone.motion.gemHeader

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
private val LongTitle = GemType.Big.copy(shadow = Shaded)
private const val LongTitlePitch = 30f

/**
 * A page about one thing (an album, a genre): the giant header, a bold title line and an
 * optional second line, then a list that may start with a toolbar. [picture] becomes a large
 * faint picture behind the top of the page. [look] sets how the title stands; only a
 * [ItemTitle.Standard] title has a second line, and only it is cut at the screen's edge when too
 * long; [titleStyle] lets a page set its standard title a size smaller. The title and second line
 * start 8 units in and run to the edge. The title lines and the list move as the screen's kind
 * declares (an item page, or a genre's calmer page). While [loading] the list shows its
 * [placeholder] after what it already holds, and [empty] is its line when it turns out to hold
 * nothing; see [GemList]. [listModifier] goes on the list (a
 * pull-down to refresh, say) and [listState] is its place, for a page that watches its scroll.
 */
@Composable
fun GemItemPage(
    header: String,
    title: String,
    subtitle: String?,
    picture: (@Composable () -> Unit)? = null,
    look: ItemTitle = ItemTitle.Standard,
    titleStyle: TextStyle = GemType.Title,
    loading: Boolean = false,
    placeholder: LoadingLook = LoadingLook.Line,
    empty: CharSequence? = null,
    listModifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    content: LazyListScope.() -> Unit,
) {
    val palette = LocalPalette.current
    val inset = Modifier.padding(start = gemUnits(8f))
    Box(Modifier.fillMaxSize()) {
        if (picture != null) HeaderPicture(content = picture)
        PageHeader(header)
        if (look == ItemTitle.Standard) {
            GemText(title, titleStyle, inset.hangFrom(look.top, titleStyle).gemHeader())
        } else {
            // Measured in the width it is drawn in, whatever side inset the page has.
            BoxWithConstraints(inset.gemHeader()) {
                val lines = rememberWrapLines(title, LongTitle, maxWidth, maxLines = 2)
                val first = baselineBelow(look.top, LongTitle)
                WrapScrollText(lines, title, LongTitle, palette.text, first, LongTitlePitch)
            }
        }
        if (subtitle != null && look == ItemTitle.Standard) {
            GemText(
                subtitle,
                GemType.Second,
                inset.hangFrom(SecondTop, GemType.Second).gemHeader(),
                color = palette.text.copy(alpha = 0.6f),
            )
        }
        GemList(
            Modifier.gemContent().then(listModifier),
            listState,
            top = look.listTop,
            loading = loading,
            placeholder = placeholder,
            empty = empty,
            content = content,
        )
    }
}

/**
 * The look of the lines under an item page's toolbar (when or who, how long, notes): semibold,
 * with a shadow, since the page's picture may stand behind them.
 */
val ItemInfo = GemType.Message.copy(shadow = Shaded)

/** The lines under an item page's toolbar, 8 units in and running to the screen's edge, each placed by [ItemInfoLine]. */
@Composable
fun ItemInfoBlock(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier.fillMaxWidth().padding(start = gemUnits(8f))) { content() }
}

/** One line of [ItemInfo] hung from [top] units, [faint] for the dimmed one; an empty one leaves its place empty. */
@Composable
fun ItemInfoLine(text: String, top: Float, faint: Boolean = false) {
    if (text.isEmpty()) return
    val colour = LocalPalette.current.text.let { if (faint) it.copy(alpha = 0.6f) else it }
    GemText(text, ItemInfo, Modifier.hangFrom(top, ItemInfo), color = colour)
}

/** One toolbar button. [description] is read out by screen readers. */
class ToolbarAction(val icon: GemIcon, val description: String, val enabled: Boolean = true, val run: () -> Unit)

/** The row of round buttons at the top of a list, and the gap of [gap] units that follows it. */
@Composable
fun GemToolbar(actions: List<ToolbarAction>, modifier: Modifier = Modifier, gap: Float = 29f) {
    Column(modifier) {
        // Three 100-unit cells are wider than the canvas: measure unbounded so the last is not
        // squeezed into what is left.
        Row(Modifier.wrapContentWidth(Alignment.Start, unbounded = true).offset(x = gemUnits(-14f))) {
            for (action in actions) {
                RoundButton(action.icon, RoundSpec.Toolbar, enabled = action.enabled, description = action.description, onClick = action.run)
            }
        }
        Spacer(Modifier.height(gemUnits(gap)))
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
            .offset(y = gemUnits(PictureBottom - PictureSize))
            // Wider than the screen: required, or the screen's width would clamp it. Its
            // overhang is shared equally to either side.
            .requiredSize(gemUnits(PictureSize))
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
            Modifier.requiredSize(gemUnits(PictureContent)).graphicsLayer {
                scaleX = PictureSize / PictureContent
                scaleY = PictureSize / PictureContent
            },
        ) { content() }
    }
}
