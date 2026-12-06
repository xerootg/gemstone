package io.github.xerootg.gemstone.home

import io.github.xerootg.gemstone.home.HomePressAction.CloseQuickList
import io.github.xerootg.gemstone.home.HomePressAction.OpenNowPlaying
import io.github.xerootg.gemstone.home.HomePressAction.PopToMenu
import io.github.xerootg.gemstone.home.HomePressAction.Stay
import io.github.xerootg.gemstone.media.MediaId
import io.github.xerootg.gemstone.media.Track
import io.github.xerootg.gemstone.media.Video
import org.junit.Assert.assertEquals
import org.junit.Test

class HomePressTest {
    private val song = Track(MediaId("phone", MediaId.Kind.Track, "1"), "song", "artist", null, "album", null, null, null, 0, null, "uri")
    private val film = Video(MediaId("phone", MediaId.Kind.Video, "2"), "film", 0, null, "uri")

    @Test
    fun anotherScreenGoesToTheMenu() {
        for (q in Queued.entries) {
            assertEquals(PopToMenu, homePress(atHome = false, quickListOpen = false, queued = q, wasInFront = true))
        }
    }

    @Test
    fun nowPlayingGoesBackToTheMenu() {
        // Now playing sits on the stack above the menu, so it is never "at home".
        assertEquals(PopToMenu, homePress(atHome = false, quickListOpen = false, queued = Queued.Audio, wasInFront = true))
    }

    @Test
    fun theOpenQuickListClosesFirst() {
        assertEquals(CloseQuickList, homePress(atHome = true, quickListOpen = true, queued = Queued.Audio, wasInFront = true))
        assertEquals(CloseQuickList, homePress(atHome = true, quickListOpen = true, queued = Queued.Nothing, wasInFront = true))
    }

    @Test
    fun theMenuOpensNowPlayingWhenSomethingIsQueued() {
        assertEquals(OpenNowPlaying, homePress(atHome = true, quickListOpen = false, queued = Queued.Audio, wasInFront = true))
    }

    @Test
    fun theMenuStaysWithNothingQueued() {
        assertEquals(Stay, homePress(atHome = true, quickListOpen = false, queued = Queued.Nothing, wasInFront = true))
    }

    @Test
    fun aVideoQueueWithNoPlayerStaysOnTheMenu() {
        assertEquals(Stay, homePress(atHome = true, quickListOpen = false, queued = Queued.Video, wasInFront = true))
    }

    @Test
    fun comingBackFromAnotherAppLandsOnTheMenu() {
        for (q in Queued.entries) {
            assertEquals(CloseQuickList, homePress(atHome = true, quickListOpen = false, queued = q, wasInFront = false))
            assertEquals(CloseQuickList, homePress(atHome = true, quickListOpen = true, queued = q, wasInFront = false))
            assertEquals(PopToMenu, homePress(atHome = false, quickListOpen = false, queued = q, wasInFront = false))
        }
    }

    @Test
    fun comingBackFromAnotherAppKeepsAForm() {
        for (q in Queued.entries) {
            assertEquals(Stay, homePress(atHome = false, quickListOpen = false, queued = q, wasInFront = false, formOnTop = true))
        }
    }

    @Test
    fun aFormGoesToTheMenuWhenTheLauncherWasInFront() {
        for (q in Queued.entries) {
            assertEquals(PopToMenu, homePress(atHome = false, quickListOpen = false, queued = q, wasInFront = true, formOnTop = true))
        }
    }

    @Test
    fun anyOtherPageGoesToTheMenuFromAnotherApp() {
        for (q in Queued.entries) {
            assertEquals(PopToMenu, homePress(atHome = false, quickListOpen = false, queued = q, wasInFront = false, formOnTop = false))
        }
    }

    @Test
    fun theMenuActsAsBeforeWhateverIsMarked() {
        // Home itself is never a form; a stray flag must not change what a press on it does.
        for (inFront in listOf(true, false)) for (open in listOf(true, false)) for (q in Queued.entries) {
            assertEquals(
                homePress(atHome = true, quickListOpen = open, queued = q, wasInFront = inFront, formOnTop = false),
                homePress(atHome = true, quickListOpen = open, queued = q, wasInFront = inFront, formOnTop = true),
            )
        }
    }

    @Test
    fun pressingRepeatedlyFlipsBetweenTheMenuAndNowPlaying() {
        var atHome = true
        val seen = List(4) {
            val action = homePress(atHome, quickListOpen = false, queued = Queued.Audio, wasInFront = true)
            atHome = action == PopToMenu
            action
        }
        assertEquals(listOf(OpenNowPlaying, PopToMenu, OpenNowPlaying, PopToMenu), seen)
    }

    @Test
    fun theQueueIsReadAsHomeShowsIt() {
        assertEquals(Queued.Nothing, queuedKind(null, emptyList()))
        assertEquals(Queued.Nothing, queuedKind(null, listOf(song)))
        // A current item left over after the queue was cleared is not something queued.
        assertEquals(Queued.Nothing, queuedKind(song, emptyList()))
        assertEquals(Queued.Audio, queuedKind(song, listOf(song)))
        assertEquals(Queued.Video, queuedKind(film, listOf(film)))
    }
}
