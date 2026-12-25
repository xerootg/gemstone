package io.github.xerootg.gemstone.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import io.github.xerootg.gemstone.motion.gemContent
import io.github.xerootg.gemstone.motion.gemHeader

/*
 * A page about one person or one conversation says who it is about before anything else: a row
 * under the giant header with their picture, their name and one dim line, in the place an item
 * page gives its title. What can be done with them starts below it, on the page's toolbar.
 */

/**
 * Where the identity row starts and how tall it is, and where the page's list starts, a little
 * clear of the row's foot, in units.
 */
const val IdentityTop = 74f
const val IdentityHeight = 64f
const val IdentityListTop = 140f

/** The identity row's picture, square, and how far in and down it stands in the row, in units. */
const val IdentityPicture = 48f
private const val PictureInset = 8f

/** Where the name and the dim line start, and where each hangs from in the row, in units. */
private const val TextLeft = PictureInset + IdentityPicture + 12f
private const val NameTop = 10f
private const val DetailTop = 35f

/**
 * Who a page is about: [picture], drawn [IdentityPicture] units square, 8 in and 8 down, the
 * [name] beside it and [detail] dim under the name. The name keeps its place whether or not there
 * is a detail, so one that arrives later does not move it. Heard as the page's heading.
 */
@Composable
fun IdentityRow(name: String, detail: String?, modifier: Modifier = Modifier, picture: @Composable () -> Unit) {
    val palette = LocalPalette.current
    Box(modifier.fillMaxWidth().height(gemUnits(IdentityHeight)).semantics(mergeDescendants = true) { heading() }) {
        Box(Modifier.padding(start = gemUnits(PictureInset), top = gemUnits(PictureInset)).size(gemUnits(IdentityPicture))) { picture() }
        GemText(name, GemType.Song, Modifier.padding(start = gemUnits(TextLeft)).hangFrom(NameTop, GemType.Song))
        if (!detail.isNullOrEmpty()) {
            GemText(
                detail,
                GemType.Detail,
                Modifier.padding(start = gemUnits(TextLeft)).hangFrom(DetailTop, GemType.Detail),
                color = palette.text.copy(alpha = Dimmed),
            )
        }
    }
}

/**
 * A page about one person or conversation: the giant [header], the [IdentityRow] under it, and
 * the page's list from [IdentityListTop], which starts with the page's toolbar. The identity row
 * moves as a page's title lines do, the list as its content. [loading], [form] and [listState]
 * are the list's, as for [GemList].
 */
@Composable
fun IdentityPage(
    header: String,
    name: String,
    detail: String?,
    picture: @Composable () -> Unit,
    listState: LazyListState = rememberLazyListState(),
    loading: Boolean = false,
    form: Boolean = false,
    content: LazyListScope.() -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        PageHeader(header)
        IdentityRow(name, detail, Modifier.padding(top = gemUnits(IdentityTop)).gemHeader(), picture)
        GemList(Modifier.gemContent(), listState, top = IdentityListTop, loading = loading, form = form, content = content)
    }
}
