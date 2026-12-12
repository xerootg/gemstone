package io.github.xerootg.gemstone.pictures

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import io.github.xerootg.gemstone.Screen
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.motion.Away
import io.github.xerootg.gemstone.motion.HeroOrigin
import io.github.xerootg.gemstone.motion.HoldTiming
import io.github.xerootg.gemstone.motion.Move
import io.github.xerootg.gemstone.motion.Moves
import io.github.xerootg.gemstone.motion.Settle
import io.github.xerootg.gemstone.motion.gemMotion
import io.github.xerootg.gemstone.motion.gemPress
import io.github.xerootg.gemstone.music.EmptyLine
import io.github.xerootg.gemstone.music.LoadingLine
import io.github.xerootg.gemstone.sources.immich.ImmichSource
import kotlinx.coroutines.flow.first
import io.github.xerootg.gemstone.sources.immich.Picture
import io.github.xerootg.gemstone.sources.immich.PictureFolder
import io.github.xerootg.gemstone.sources.troubleLine
import io.github.xerootg.gemstone.ui.ListTop
import io.github.xerootg.gemstone.ui.LocalOverlay
import io.github.xerootg.gemstone.ui.LocalPalette
import io.github.xerootg.gemstone.ui.MenuAction
import io.github.xerootg.gemstone.ui.PageHeader
import io.github.xerootg.gemstone.ui.TitleSlotTop
import io.github.xerootg.gemstone.ui.GemText
import io.github.xerootg.gemstone.ui.GemType
import io.github.xerootg.gemstone.ui.hangFrom
import io.github.xerootg.gemstone.ui.gemUnits
import io.github.xerootg.gemstone.ui.keptLineNow
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The folder's name under the header: a bold line a size below an item page's title. */
private val FolderTitle = GemType.Title.copy(fontSize = 32.sp)

/**
 * The title rises a little from just behind the page as it arrives, is gone the moment the owner
 * goes deeper, sinks back on the way out, and coming back simply appears once the return is over.
 */
private val TitleMoves = Moves(
    enterForward = Move(Away(y = 10f, z = 40f), Settle.Standard),
    exitForward = Move.Vanish,
    enterBack = Move.AtEnd,
    exitBack = Move(Away(y = 10f, z = 40f), Settle.Firm),
)

/** The line a hold menu's share shows while the original is fetched. */
const val Sharing = "getting the picture to share…"

/** Why a video's share is greyed. */
const val NoVideoShare = "only pictures are shared from here, not videos"

/**
 * One folder (an album or a month) as a grid of its pictures, newest first, read a month at a time
 * as the grid nears its end: the giant header with the folder's name under it, and below the same
 * grid as the pictures page, each tile a picture alone, or a video with its play mark. A tile opens
 * the viewer at that picture; holding it offers share.
 */
@Composable
fun PictureFolderScreen(app: GemApp, folder: PictureFolder, open: (Screen, HeroOrigin?) -> Unit) {
    val source by app.pictures.source.collectAsState()
    Box(Modifier.fillMaxSize()) {
        PageHeader(folder.name.lowercase())
        GemText(
            folder.name,
            FolderTitle,
            Modifier.padding(start = gemUnits(8f)).width(gemUnits(264f)).hangFrom(TitleSlotTop, FolderTitle).gemMotion(TitleMoves),
        )
        Box(Modifier.fillMaxSize().padding(top = gemUnits(ListTop)).gemMotion(GridMoves)) {
            when (val built = source) {
                null -> PictureGrid(0, line = { LoadingLine() }) {}
                else -> HoldTiming { FolderGrid(app, built, folder, open) }
            }
        }
    }
}

@Composable
private fun FolderGrid(app: GemApp, source: ImmichSource, folder: PictureFolder, open: (Screen, HeroOrigin?) -> Unit) {
    val palette = LocalPalette.current
    val overlay = LocalOverlay.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // The source read again (counts refreshed), the grid reads the folder again too.
    val revision by source.revision.collectAsState()
    val fresh = remember(source, folder, revision) { app.pictures.list(source, folder) }
    // The grid keeps drawing what it had until the fresh read's first pictures land, so coming
    // back to the app after a while does not empty it and drop the owner back to the top.
    var list by remember(source, folder) { mutableStateOf(fresh) }
    LaunchedEffect(fresh) {
        fresh.more()
        snapshotFlow { fresh.items }.first { it != null }
        list = fresh
    }
    var shareLine by remember { mutableStateOf<String?>(null) }
    val items = list.items.orEmpty()
    // A fresh read that fails says so over what is still shown, and its retry is the one asked.
    val failing = if (fresh.trouble != null) fresh else list
    val trouble = failing.trouble
    // One share at a time: a second of the same picture would write over the first's file.
    val share: (Picture) -> Unit = { picture ->
        if (shareLine != Sharing) {
            shareLine = Sharing
            scope.launch { shareLine = app.pictureShare.share(context, source, picture.id) }
        }
    }
    // A line saying a share went wrong clears by itself, or at the next tap on a picture.
    LaunchedEffect(shareLine) {
        if (shareLine == null || shareLine == Sharing) return@LaunchedEffect
        delay(ShareLineMs)
        shareLine = null
    }
    // Shown from what was kept, the line says so and how old it is; a tap asks again.
    val access by source.access.collectAsState()
    val kept = keptLineNow(access)
    val line: (@Composable () -> Unit)? = when {
        shareLine != null -> { { EmptyLine(shareLine.orEmpty()) } }
        trouble != null -> { { EmptyLine(troubleLine(trouble), Modifier.gemPress(highlight = palette.text) { app.sources.retry(); failing.retry() }) } }
        kept != null && items.isNotEmpty() -> { { EmptyLine(kept, Modifier.gemPress(highlight = palette.text) { app.sources.retry(); failing.retry() }) } }
        list.items == null -> { { LoadingLine() } }
        items.isEmpty() && list.done -> { { EmptyLine("nothing in here") } }
        else -> null
    }
    PictureGrid(items.size, line, onNearEnd = list::more) { index ->
        val picture = items[index]
        PictureTile(
            picture.artwork,
            description = "${if (picture.video) "video" else "picture"} ${index + 1}${if (list.done) " of ${items.size}" else ""}",
            video = picture.video,
            onLongClick = {
                val blocked = if (picture.video) NoVideoShare else null
                overlay.show(folder.name, listOf(MenuAction("share", blocked) { share(picture) }))
            },
        ) {
            if (shareLine != Sharing) shareLine = null
            open(Screen.PictureViewer(folder, index, slideshow = false), null)
        }
    }
}
