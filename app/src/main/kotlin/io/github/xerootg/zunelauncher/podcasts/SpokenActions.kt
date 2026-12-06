package io.github.xerootg.zunelauncher.podcasts

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import io.github.xerootg.zunelauncher.Screen
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.media.Playable
import io.github.xerootg.zunelauncher.motion.HeroOrigin
import io.github.xerootg.zunelauncher.motion.LocalTransition
import io.github.xerootg.zunelauncher.offline.itemEntries
import io.github.xerootg.zunelauncher.ui.LocalOverlay
import io.github.xerootg.zunelauncher.ui.MenuAction

/**
 * What audiobook and episode rows and buttons do: play from where the owner left off, from the
 * start, or from a chapter, then show now playing.
 */
class SpokenActions(
    private val app: ZuneApp,
    private val open: (Screen, HeroOrigin?) -> Unit,
    private val departing: () -> Boolean,
    private val showMenu: (String, List<MenuAction>) -> Unit,
) {
    /**
     * Plays [list] from [index], that item from [startMs], or from where it was left when none
     * is given: the list's copy of the place to begin with, corrected by the player from the
     * source as it starts. The item already in the player just carries on from where it is,
     * which is fresher than any copy of the place a list holds.
     */
    fun play(list: List<Playable>, index: Int, startMs: Long? = null) {
        // Once the page is on its way out, a second tap must not start things again.
        if (departing() || index !in list.indices) return
        val item = list[index]
        val playback = app.playback
        if (startMs == null && playback.current.value?.id == item.id) {
            if (!playback.ongoing.value) playback.playPause()
        } else {
            playback.play(list, index, startMs ?: resumeOf(item), resume = startMs == null)
        }
        open(Screen.NowPlaying, null)
    }

    /**
     * The hold menu: play, or play from the start, which only means something once it was heard
     * partway, and keeping it on the phone.
     */
    fun menu(list: List<Playable>, index: Int) {
        val item = list.getOrNull(index) ?: return
        val blocked = if (resumeOf(item) > 0) null else "already plays from the start; once heard partway, this starts it over"
        showMenu(
            item.title,
            listOf(
                MenuAction("play") { play(list, index) },
                MenuAction("play from start", blocked) { play(list, index, startMs = 0) },
            ) + app.offline.itemEntries(item),
        )
    }
}

@Composable
fun rememberSpokenActions(app: ZuneApp, open: (Screen, HeroOrigin?) -> Unit): SpokenActions {
    val overlay = LocalOverlay.current
    val departing by rememberUpdatedState(LocalTransition.current.departing)
    return remember(app, open, overlay) { SpokenActions(app, open, { departing }, overlay::show) }
}
