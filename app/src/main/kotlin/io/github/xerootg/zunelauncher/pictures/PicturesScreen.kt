package io.github.xerootg.zunelauncher.pictures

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
import io.github.xerootg.zunelauncher.Screen
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.media.SourceTrouble
import io.github.xerootg.zunelauncher.motion.HeroOrigin
import io.github.xerootg.zunelauncher.motion.HoldTiming
import io.github.xerootg.zunelauncher.motion.zuneItem
import io.github.xerootg.zunelauncher.motion.zuneMotion
import io.github.xerootg.zunelauncher.motion.zunePress
import io.github.xerootg.zunelauncher.music.EmptyLine
import io.github.xerootg.zunelauncher.music.LoadingLine
import io.github.xerootg.zunelauncher.music.rememberPlace
import io.github.xerootg.zunelauncher.sources.Account
import io.github.xerootg.zunelauncher.sources.ServerException
import io.github.xerootg.zunelauncher.sources.immich.ImmichSource
import io.github.xerootg.zunelauncher.sources.immich.PictureFolder
import io.github.xerootg.zunelauncher.sources.troubleLine
import io.github.xerootg.zunelauncher.ui.AllLines
import io.github.xerootg.zunelauncher.ui.LocalOverlay
import io.github.xerootg.zunelauncher.ui.LocalPalette
import io.github.xerootg.zunelauncher.ui.MenuAction
import io.github.xerootg.zunelauncher.ui.ZunePivot
import io.github.xerootg.zunelauncher.ui.ZuneRow
import io.github.xerootg.zunelauncher.ui.ZuneScreen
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
fun PicturesScreen(app: ZuneApp, open: (Screen, HeroOrigin?) -> Unit) {
    val account by app.pictures.account.collectAsState()
    val source by app.pictures.source.collectAsState()
    ZuneScreen("pictures", contentTop = 65f, contentMotion = { zuneMotion(GridMoves) }) {
        if (account == null) {
            ZuneRow(
                title = "add an immich server",
                detail = "your albums and timeline from immich show here",
                detailLines = AllLines,
                modifier = Modifier.zuneItem(0),
            ) { open(Screen.Account(null, Account.IMMICH), null) }
            return@ZuneScreen
        }
        HoldTiming {
            ZunePivot(Sections) { page ->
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
private fun FolderSection(app: ZuneApp, source: ImmichSource, albums: Boolean, open: (Screen, HeroOrigin?) -> Unit) {
    val palette = LocalPalette.current
    val overlay = LocalOverlay.current
    val revision by source.revision.collectAsState()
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
            EmptyLine(troubleLine(shown.trouble), Modifier.zunePress(highlight = palette.text, onClick = retry))
        }) {}
        is Folders.Shown -> {
            val list = shown.folders
            val empty = when {
                list.isNotEmpty() -> null
                albums -> "no albums on the server yet"
                else -> "no pictures on the server yet"
            }
            PictureGrid(list.size, line = empty?.let { { EmptyLine(it) } }) { index ->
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
