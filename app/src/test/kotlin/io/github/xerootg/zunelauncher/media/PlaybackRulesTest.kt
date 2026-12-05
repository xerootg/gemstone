package io.github.xerootg.zunelauncher.media

import androidx.media3.common.C
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackRulesTest {
    @Test
    fun playState() {
        assertEquals(PlayState.Playing, PlaybackRules.playState(Player.STATE_READY, true, true))
        // Ready and wanting to play but held back, as when another app has audio focus.
        assertEquals(PlayState.Paused, PlaybackRules.playState(Player.STATE_READY, true, false))
        assertEquals(PlayState.Paused, PlaybackRules.playState(Player.STATE_READY, false, false))
        assertEquals(PlayState.Buffering, PlaybackRules.playState(Player.STATE_BUFFERING, true, false))
        assertEquals(PlayState.Paused, PlaybackRules.playState(Player.STATE_BUFFERING, false, false))
        assertEquals(PlayState.Idle, PlaybackRules.playState(Player.STATE_IDLE, true, false))
        assertEquals(PlayState.Ended, PlaybackRules.playState(Player.STATE_ENDED, true, false))
    }

    @Test
    fun playPauseFollowsIntentNotSound() {
        fun action(state: Int, playWhenReady: Boolean, items: Int = 3) = PlaybackRules.playPauseAction(state, playWhenReady, items)
        assertEquals(PlayPauseAction.Pause, action(Player.STATE_READY, true))
        // Buffering, or held back by audio focus: nothing is heard yet, but the press must pause.
        assertEquals(PlayPauseAction.Pause, action(Player.STATE_BUFFERING, true))
        assertEquals(PlayPauseAction.Play, action(Player.STATE_BUFFERING, false))
        assertEquals(PlayPauseAction.Play, action(Player.STATE_READY, false))
        // Ended or never prepared: play starts things again even though play was last asked for.
        assertEquals(PlayPauseAction.Play, action(Player.STATE_ENDED, true))
        assertEquals(PlayPauseAction.Play, action(Player.STATE_IDLE, true))
        assertEquals(PlayPauseAction.Nothing, action(Player.STATE_READY, true, items = 0))
        assertEquals(PlayPauseAction.Nothing, action(Player.STATE_IDLE, false, items = 0))
    }

    @Test
    fun ongoingOnlyWhileMoreIsMeantToBeHeard() {
        assertTrue(PlaybackRules.isOngoing(Player.STATE_READY, true, 3))
        assertTrue(PlaybackRules.isOngoing(Player.STATE_BUFFERING, true, 3))
        assertFalse(PlaybackRules.isOngoing(Player.STATE_READY, false, 3))
        // Played to the end of the queue: play is still asked for, but nothing more will come.
        assertFalse(PlaybackRules.isOngoing(Player.STATE_ENDED, true, 3))
        assertFalse(PlaybackRules.isOngoing(Player.STATE_IDLE, true, 3))
        assertFalse(PlaybackRules.isOngoing(Player.STATE_READY, true, 0))
    }

    @Test
    fun repeatModeRoundTrips() {
        for (mode in RepeatMode.entries) {
            assertEquals(mode, PlaybackRules.repeatMode(PlaybackRules.playerRepeatMode(mode)))
        }
    }

    @Test
    fun playNextGoesRightAfterTheCurrentItem() {
        assertEquals(0, PlaybackRules.playNextIndex(queueSize = 0, currentIndex = 0))
        assertEquals(0, PlaybackRules.playNextIndex(queueSize = 0, currentIndex = -1))
        assertEquals(3, PlaybackRules.playNextIndex(queueSize = 5, currentIndex = 2))
        assertEquals(5, PlaybackRules.playNextIndex(queueSize = 5, currentIndex = 4))
    }

    @Test
    fun unknownTimesBecomeZero() {
        assertEquals(0, PlaybackRules.knownTime(C.TIME_UNSET))
        assertEquals(0, PlaybackRules.knownTime(-5))
        assertEquals(1500, PlaybackRules.knownTime(1500))
    }

    @Test
    fun placesOfGoneLeaveTheCurrentItemAndGoHighestFirst() {
        val sources = listOf("server", "yt", "yt", null, "phone", "yt")
        assertEquals(listOf(5, 2), PlaybackRules.placesOfGone(sources, setOf("yt"), current = 1))
        assertEquals(listOf(5, 2, 1), PlaybackRules.placesOfGone(sources, setOf("yt"), current = 0))
        assertEquals(emptyList<Int>(), PlaybackRules.placesOfGone(sources, setOf("other"), current = 0))
    }

    @Test
    fun validIndex() {
        assertTrue(PlaybackRules.validIndex(0, 1))
        assertFalse(PlaybackRules.validIndex(1, 1))
        assertFalse(PlaybackRules.validIndex(-1, 3))
    }

    // A player's step through [order]: the place after [at] in that order, wrapping round when
    // the whole queue repeats.
    private fun stepper(order: List<Int>, repeatAll: Boolean = false): (Int) -> Int = { at ->
        val k = order.indexOf(at) + 1
        when {
            k < order.size -> order[k]
            repeatAll -> order.first()
            else -> C.INDEX_UNSET
        }
    }

    @Test
    fun upNextFollowsThePlayersOrder() {
        val inOrder = stepper(listOf(0, 1, 2, 3, 4))
        assertEquals(listOf(2, 3, 4), PlaybackRules.upNextPlaces(1, 3, inOrder))
        assertEquals(listOf(4), PlaybackRules.upNextPlaces(3, 3, inOrder))
        assertEquals(emptyList<Int>(), PlaybackRules.upNextPlaces(4, 3, inOrder))
        assertEquals(emptyList<Int>(), PlaybackRules.upNextPlaces(-1, 3, inOrder))
        // Shuffled: what is heard after place 1 is the shuffle order, not the places after it.
        val shuffled = stepper(listOf(3, 1, 4, 0, 2))
        assertEquals(listOf(4, 0, 2), PlaybackRules.upNextPlaces(1, 3, shuffled))
    }

    @Test
    fun upNextWrapsOnceWhenTheQueueRepeats() {
        assertEquals(listOf(0, 1), PlaybackRules.upNextPlaces(4, 2, stepper(listOf(0, 1, 2, 3, 4), repeatAll = true)))
        // A queue shorter than the look-ahead lists each other song once, never the current one.
        assertEquals(listOf(0), PlaybackRules.upNextPlaces(1, 3, stepper(listOf(0, 1), repeatAll = true)))
        assertEquals(emptyList<Int>(), PlaybackRules.upNextPlaces(0, 3, stepper(listOf(0), repeatAll = true)))
    }

    @Test
    fun lookAheadTreatsRepeatOneAsOff() {
        assertEquals(Player.REPEAT_MODE_OFF, PlaybackRules.lookAheadRepeatMode(Player.REPEAT_MODE_ONE))
        assertEquals(Player.REPEAT_MODE_ALL, PlaybackRules.lookAheadRepeatMode(Player.REPEAT_MODE_ALL))
        assertEquals(Player.REPEAT_MODE_OFF, PlaybackRules.lookAheadRepeatMode(Player.REPEAT_MODE_OFF))
    }

    @Test
    fun videoItemsDeclareFilmSound() {
        assertEquals(C.AUDIO_CONTENT_TYPE_MOVIE, PlaybackRules.contentType(MediaMetadata.MEDIA_TYPE_VIDEO))
        assertEquals(C.AUDIO_CONTENT_TYPE_MUSIC, PlaybackRules.contentType(MediaMetadata.MEDIA_TYPE_MUSIC))
        // Nothing playing, or an item queued without a type, is treated as music.
        assertEquals(C.AUDIO_CONTENT_TYPE_MUSIC, PlaybackRules.contentType(null))
    }

    @Test
    fun onlyAMusicQueueIsPutBackAfterVideos() {
        val music = MediaMetadata.MEDIA_TYPE_MUSIC
        val video = MediaMetadata.MEDIA_TYPE_VIDEO
        assertTrue(PlaybackRules.isMusicQueue(listOf(music, music)))
        assertTrue(PlaybackRules.isMusicQueue(listOf(null)))
        assertFalse(PlaybackRules.isMusicQueue(emptyList()))
        // Videos still queued from an earlier visit to the player are not music to keep.
        assertFalse(PlaybackRules.isMusicQueue(listOf(video)))
        assertFalse(PlaybackRules.isMusicQueue(listOf(music, video)))
    }

    @Test
    fun aVideoPlaysOnlyWhileItsScreenIsInFront() {
        // A play from the lock screen or a headset with the player out of sight is undone.
        assertTrue(PlaybackRules.holdsVideoBack(currentIsVideo = true, playWhenReady = true, videoInFront = false))
        assertFalse(PlaybackRules.holdsVideoBack(currentIsVideo = true, playWhenReady = true, videoInFront = true))
        // Already paused: nothing to undo.
        assertFalse(PlaybackRules.holdsVideoBack(currentIsVideo = true, playWhenReady = false, videoInFront = false))
        // Music plays on in the background as it always has.
        assertFalse(PlaybackRules.holdsVideoBack(currentIsVideo = false, playWhenReady = true, videoInFront = false))
    }

    @Test
    fun closingThePlayerPutsBackOnlyWhatVideosReplaced() {
        assertEquals(AfterVideo.Restore, PlaybackRules.afterVideo(currentIsVideo = true, queueSize = 3, setAsideSize = 10))
        assertEquals(AfterVideo.Clear, PlaybackRules.afterVideo(currentIsVideo = true, queueSize = 3, setAsideSize = 0))
        // The session turned the videos down and kept the music: leave it.
        assertEquals(AfterVideo.Leave, PlaybackRules.afterVideo(currentIsVideo = false, queueSize = 10, setAsideSize = 10))
        // The service was lost and came back empty: the music still comes back.
        assertEquals(AfterVideo.Restore, PlaybackRules.afterVideo(currentIsVideo = false, queueSize = 0, setAsideSize = 10))
        assertEquals(AfterVideo.Leave, PlaybackRules.afterVideo(currentIsVideo = false, queueSize = 0, setAsideSize = 0))
    }

    @Test
    fun anOldPlayerScreenCannotUndoNewerVideos() {
        assertTrue(PlaybackRules.isLatestVideoSession(screenSession = 4, latestSession = 4))
        // Videos were started again before the old screen went: its pause and its putting back
        // of the music would land on the new ones, so they do nothing.
        assertFalse(PlaybackRules.isLatestVideoSession(screenSession = 4, latestSession = 5))
    }

    @Test
    fun aSecondStartWhileTheScreenIsUpIsStillThatScreensToClose() {
        // Started again before the screen began to leave (it was still flipping in, say, and no
        // second screen opened): the one screen up takes the new videos on, so its clean-up holds.
        val held = PlaybackRules.screenVideoSession(held = 4, latest = 5, departing = false)
        assertEquals(5, held)
        assertTrue(PlaybackRules.isLatestVideoSession(held, latestSession = 5))
        // Started while it was leaving: those belong to the screen they open, and this one's
        // clean-up must not touch them.
        val leaving = PlaybackRules.screenVideoSession(held = 4, latest = 5, departing = true)
        assertEquals(4, leaving)
        assertFalse(PlaybackRules.isLatestVideoSession(leaving, latestSession = 5))
    }

    @Test
    fun aspectAllowsForNonSquarePixels() {
        assertEquals(16f / 9f, PlaybackRules.aspectOf(1920, 1080, 1f), 0.001f)
        // Anamorphic: 720 stored columns shown 1.5 times as wide.
        assertEquals(720f * 1.5f / 480f, PlaybackRules.aspectOf(720, 480, 1.5f), 0.001f)
        assertEquals(0f, PlaybackRules.aspectOf(0, 0, 1f), 0f)
        assertEquals(0f, PlaybackRules.aspectOf(1920, 1080, 0f), 0f)
    }

    @Test
    fun onlyPlayingThroughCountsAsFinished() {
        assertTrue(PlaybackRules.finishedBy(Player.MEDIA_ITEM_TRANSITION_REASON_AUTO))
        assertTrue(PlaybackRules.finishedBy(Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT))
        assertFalse(PlaybackRules.finishedBy(Player.MEDIA_ITEM_TRANSITION_REASON_SEEK))
        assertFalse(PlaybackRules.finishedBy(Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED))
    }

    @Test
    fun spokenWordIsSpeechAndPlaysAtTheListeningSpeed() {
        assertTrue(PlaybackRules.isSpoken(MediaMetadata.MEDIA_TYPE_AUDIO_BOOK))
        assertTrue(PlaybackRules.isSpoken(MediaMetadata.MEDIA_TYPE_PODCAST_EPISODE))
        assertFalse(PlaybackRules.isSpoken(MediaMetadata.MEDIA_TYPE_MUSIC))
        assertFalse(PlaybackRules.isSpoken(null))
        assertEquals(C.AUDIO_CONTENT_TYPE_SPEECH, PlaybackRules.contentType(MediaMetadata.MEDIA_TYPE_AUDIO_BOOK))
        assertEquals(1.5f, PlaybackRules.speedFor(MediaMetadata.MEDIA_TYPE_PODCAST_EPISODE, 1.5f))
        // Music and video never take the listening speed.
        assertEquals(1f, PlaybackRules.speedFor(MediaMetadata.MEDIA_TYPE_MUSIC, 1.5f))
        assertEquals(1f, PlaybackRules.speedFor(MediaMetadata.MEDIA_TYPE_VIDEO, 1.5f))
    }

    @Test
    fun nextStaysOfferedOnABookQueuedAlone() {
        // What the player offers for one seekable item that is not live: no next, as there is no next item.
        val alone = setOf(Player.COMMAND_PLAY_PAUSE, Player.COMMAND_SEEK_FORWARD, Player.COMMAND_SEEK_BACK, Player.COMMAND_SEEK_TO_PREVIOUS)
        // The set the session is told, built from the player's own as the spoken player builds it.
        fun offered(spoken: Boolean, raw: Set<Int>) =
            if (PlaybackRules.offersSpokenNext(spoken, Player.COMMAND_SEEK_FORWARD in raw)) raw + Player.COMMAND_SEEK_TO_NEXT else raw
        assertTrue(Player.COMMAND_SEEK_TO_NEXT in offered(spoken = true, alone))
        // Music keeps the player's own set, and so does spoken word that cannot be moved through.
        assertEquals(alone, offered(spoken = false, alone))
        assertEquals(setOf(Player.COMMAND_PLAY_PAUSE), offered(spoken = true, setOf(Player.COMMAND_PLAY_PAUSE)))
    }

    @Test
    fun onlyAnArrivalNobodyPlacedGoesToTheLeftPlace() {
        val auto = Player.MEDIA_ITEM_TRANSITION_REASON_AUTO
        val seek = Player.MEDIA_ITEM_TRANSITION_REASON_SEEK
        val queue = Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED
        // The queue moving on to an older episode, and a tap on one in the song list.
        assertTrue(PlaybackRules.resumesOnArrival(spoken = true, auto, 0, placed = false))
        assertTrue(PlaybackRules.resumesOnArrival(spoken = true, seek, 0, placed = false))
        // A play from where it was left starts at a list's copy, which the source may correct.
        assertTrue(PlaybackRules.resumesOnArrival(spoken = true, queue, 600_000, placed = false))
        // The current episode taken out of the queue lands on the next, which nobody placed.
        assertTrue(PlaybackRules.resumesOnArrival(spoken = true, queue, 0, placed = false))
        // A play that named its start, music, and a seek to a place inside the item are left alone.
        assertFalse(PlaybackRules.resumesOnArrival(spoken = true, queue, 0, placed = true))
        assertFalse(PlaybackRules.resumesOnArrival(spoken = false, auto, 0, placed = false))
        assertFalse(PlaybackRules.resumesOnArrival(spoken = true, seek, 60_000, placed = false))
        // Repeating an item is not arriving at it.
        assertFalse(PlaybackRules.resumesOnArrival(spoken = true, Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT, 0, placed = false))
    }

    @Test
    fun theAnsweredPlaceMovesTheItemOnlyWhileTheOwnerHasNotMoved() {
        assertTrue(PlaybackRules.movesToResume(arrivedMs = 0, positionMs = 400, resumeMs = 600_000))
        // Another device went back since the list was read.
        assertTrue(PlaybackRules.movesToResume(arrivedMs = 600_000, positionMs = 600_500, resumeMs = 300_000))
        // Begun again or finished on another device: back to the start.
        assertTrue(PlaybackRules.movesToResume(arrivedMs = 600_000, positionMs = 600_500, resumeMs = 0))
        assertFalse(PlaybackRules.movesToResume(arrivedMs = 0, positionMs = 400, resumeMs = 0))
        // No answer leaves the item where it began.
        assertFalse(PlaybackRules.movesToResume(arrivedMs = 600_000, positionMs = 600_500, resumeMs = null))
        assertFalse(PlaybackRules.movesToResume(arrivedMs = 600_000, positionMs = 600_500, resumeMs = 601_000))
        // Heard on a while, or seeked away (back or on) before the answer came.
        assertFalse(PlaybackRules.movesToResume(arrivedMs = 0, positionMs = 20_000, resumeMs = 600_000))
        assertFalse(PlaybackRules.movesToResume(arrivedMs = 600_000, positionMs = 10_000, resumeMs = 300_000))
    }

    @Test
    fun aFailedSongIsLoadedOnceMoreThenPassedOverButNeverForEver() {
        var forgotten = 0
        val forgets = { forgotten++; true }
        fun failure(passesOver: Boolean = true, retried: Boolean = false, forget: () -> Boolean = forgets, inARow: Int = 0, hasNext: Boolean = true) =
            PlaybackRules.onFailure(passesOver, retried, forget, inARow, hasNext)
        // Sources that do not pass failures over stop where they failed, as before, and are not asked to forget anything.
        assertEquals(OnFailure.Stay, failure(passesOver = false))
        assertEquals(0, forgotten)
        assertEquals(OnFailure.Retry, failure())
        assertEquals(1, forgotten)
        // Once tried again, or with no address kept to let go of, it is passed over.
        assertEquals(OnFailure.Next, failure(retried = true))
        assertEquals(OnFailure.Next, failure(forget = { false }))
        assertEquals(OnFailure.Stay, failure(retried = true, hasNext = false))
        assertEquals(OnFailure.Next, failure(retried = true, inARow = PlaybackRules.MOST_PASSED_OVER - 1))
        assertEquals(OnFailure.Stay, failure(retried = true, inARow = PlaybackRules.MOST_PASSED_OVER))
    }

    @Test
    fun repeatingOneSongFindsTheNextAsIfRepeatWereOff() {
        assertEquals(Player.REPEAT_MODE_OFF, PlaybackRules.repeatForNext(Player.REPEAT_MODE_ONE))
        assertEquals(Player.REPEAT_MODE_ALL, PlaybackRules.repeatForNext(Player.REPEAT_MODE_ALL))
        assertEquals(Player.REPEAT_MODE_OFF, PlaybackRules.repeatForNext(Player.REPEAT_MODE_OFF))
    }
}
