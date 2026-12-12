package io.github.xerootg.gemstone.pictures

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import io.github.xerootg.gemstone.Screen
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.media.SourceTrouble
import io.github.xerootg.gemstone.motion.HeroOrigin
import io.github.xerootg.gemstone.motion.HoldTiming
import io.github.xerootg.gemstone.motion.gemItem
import io.github.xerootg.gemstone.motion.gemMotion
import io.github.xerootg.gemstone.motion.gemPress
import io.github.xerootg.gemstone.music.EmptyLine
import io.github.xerootg.gemstone.music.LoadingLine
import io.github.xerootg.gemstone.music.rememberPlace
import io.github.xerootg.gemstone.sources.Account
import io.github.xerootg.gemstone.sources.ServerException
import io.github.xerootg.gemstone.sources.immich.ImmichSource
import io.github.xerootg.gemstone.sources.immich.PictureFolder
import io.github.xerootg.gemstone.sources.troubleLine
import io.github.xerootg.gemstone.ui.AllLines
import io.github.xerootg.gemstone.ui.LocalOverlay
import io.github.xerootg.gemstone.ui.LocalPalette
import io.github.xerootg.gemstone.ui.MenuAction
import io.github.xerootg.gemstone.ui.GemPivot
import io.github.xerootg.gemstone.ui.GemRow
import io.github.xerootg.gemstone.ui.GemScreen
import kotlinx.coroutines.CancellationException

private val Sections = listOf("albums", "timeline")

/**
 * The pictures page: the owner's Immich library as a twist of two sections, its albums and its
 * timeline by month, newest first, each a grid of folder tiles (a picture, how many it holds,
 * its name). A tile opens the folder's own grid; holding it offers a slideshow of it. With no
 * Immich server the page holds one row that leads to adding one. While the server cannot be read,
 * a section says why in one line, and tapping the line asks again.
 */
@Composable
fun PicturesScreen(app: GemApp, open: (Screen, HeroOrigin?) -> Unit) {
    val account by app.pictures.account.collectAsState()
    val source by app.pictures.source.collectAsState()
    GemScreen("pictures", contentTop = 65f, contentMotion = { gemMotion(GridMoves) }) {
        if (account == null) {
            GemRow(
                title = "add an immich server",
                detail = "your albums and timeline from immich show here",
                detailLines = AllLines,
                modifier = Modifier.gemItem(0),
            ) { open(Screen.Account(null, Account.IMMICH), null) }
            return@GemScreen
        }
        HoldTiming {
            GemPivot(Sections) { page ->
                // The account's source is built off the main thread; until then the section is loading.
                when (val built = source) {
                    null -> PictureGrid(0, line = { LoadingLine() }) {}
                    else -> FolderSection(app, built, albums = page == 0, open)
                }
            }
        }
    }
}

/** What a section has read: nothing yet, its folders, or why it could not. */
private sealed interface Folders {
    data object Loading : Folders
    class Shown(val folders: List<PictureFolder>) : Folders
    class Failed(val trouble: SourceTrouble) : Folders
}

/** One section's grid of folders: the albums, or the months of the timeline. */
@Composable
private fun FolderSection(app: GemApp, source: ImmichSource, albums: Boolean, open: (Screen, HeroOrigin?) -> Unit) {
    val palette = LocalPalette.current
    val overlay = LocalOverlay.current
    val revision by source.revision.collectAsState()
    val access by source.access.collectAsState()
    var attempt by remember { mutableIntStateOf(0) }
    val folders by produceState<Folders>(Folders.Loading, source, revision, attempt) {
        value = try {
            Folders.Shown(if (albums) source.albums() else source.months())
        } catch (e: CancellationException) {
            throw e
        } catch (e: ServerException) {
            Folders.Failed(e.trouble)
        }
    }
    val retry: () -> Unit = {
        app.sources.retry()
        attempt++
    }
    when (val shown = folders) {
        Folders.Loading -> PictureGrid(0, line = { LoadingLine() }) {}
        is Folders.Failed -> PictureGrid(0, line = {
            EmptyLine(troubleLine(shown.trouble), Modifier.gemPress(highlight = palette.text, onClick = retry))
        }) {}
        is Folders.Shown -> {
            val list = shown.folders
            val empty = when {
                list.isNotEmpty() -> null
                albums -> "no albums on the server yet"
                else -> "no pictures on the server yet"
            }
            // Shown from what was kept, the line says so and how old it is; a tap asks again.
            val kept = access.keptAt?.let { at -> access.trouble?.let { troubleLine(it, at) } }
            val line: (@Composable () -> Unit)? = when {
                kept != null -> { { EmptyLine(kept, Modifier.gemPress(highlight = palette.text, onClick = retry)) } }
                empty != null -> { { EmptyLine(empty) } }
                else -> null
            }
            PictureGrid(list.size, line = line) { index ->
                val folder = list[index]
                val name = rememberPlace()
                // Started afresh for each folder and cover, as a row may be reused for another
                // folder and a refresh may bring a new cover.
                var cover by remember(source, folder.key, folder.cover) { mutableStateOf(folder.cover) }
                LaunchedEffect(source, folder.key, folder.cover) {
                    if (cover == null) cover = try {
                        source.coverOf(folder)
                    } catch (e: ServerException) {
                        null
                    }
                }
                PictureTile(
                    cover,
                    description = "${folder.name}, ${folder.count} ${if (folder.count == 1) "picture" else "pictures"}",
                    count = folder.count,
                    name = folder.name,
                    namePlace = name,
                    onLongClick = {
                        overlay.show(folder.name, listOf(MenuAction("slideshow") { open(Screen.PictureViewer(folder, 0, slideshow = true), null) }))
                    },
                ) { open(Screen.PictureFolder(folder), HeroOrigin(folder.key, name.rect)) }
            }
        }
    }
}
