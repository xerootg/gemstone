package io.github.xerootg.zunelauncher.videos

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import io.github.xerootg.zunelauncher.Screen
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.media.Video
import io.github.xerootg.zunelauncher.motion.HeroOrigin
import io.github.xerootg.zunelauncher.motion.LocalTransition
import io.github.xerootg.zunelauncher.ui.LocalOverlay
import io.github.xerootg.zunelauncher.ui.MenuAction

/**
 * What video rows do: play a list from one video in the player, from where the owner left it
 * when a server remembers that, or from its start on request.
 */
class VideoActions(private val app: ZuneApp, private val open: (Screen, HeroOrigin?) -> Unit, private val departing: () -> Boolean, private val showMenu: (String, List<MenuAction>) -> Unit) {
    /** Plays [list] from [index], that video from where it was left. */
    fun play(list: List<Video>, index: Int, fromStart: Boolean = false) {
        // Once the page is on its way out the player is already coming; starting videos again
        // from here would hand the one player a second set it never opened.
        if (departing() || index !in list.indices) return
        app.playback.playVideos(list, index, if (fromStart) 0 else list[index].resumeMs)
        open(Screen.VideoPlayer, null)
    }

    /** The hold menu for a video: playing it from its start, which only means something once it was left partway. */
    fun menu(list: List<Video>, index: Int) {
        val video = list.getOrNull(index) ?: return
        val blocked = if (video.resumeMs > 0) null else "already plays from the start; once watched partway, this starts it over"
        showMenu(video.title, listOf(MenuAction("play from start", blocked) { play(list, index, fromStart = true) }))
    }
}

@Composable
fun rememberVideoActions(app: ZuneApp, open: (Screen, HeroOrigin?) -> Unit): VideoActions {
    val overlay = LocalOverlay.current
    val departing by rememberUpdatedState(LocalTransition.current.departing)
    return remember(app, open, overlay) { VideoActions(app, open, { departing }, overlay::show) }
}
