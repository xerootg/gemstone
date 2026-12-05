package io.github.xerootg.zunelauncher.media

import androidx.media3.common.C
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player

enum class PlayState { Idle, Buffering, Playing, Paused, Ended }

enum class RepeatMode { Off, One, All }

/** What closing the video player does to the queue. */
internal enum class AfterVideo {
    /** Put back the music that videos replaced. */
    Restore,

    /** Empty the queue: there was no music to put back. */
    Clear,

    /** Leave the queue alone: it is not videos, so whatever is there is not the player's to change. */
    Leave,
}

/** What a play/pause press should do. */
internal enum class PlayPauseAction { Pause, Play, Nothing }

/** What the player does when the item it is on cannot be played. */
internal enum class OnFailure {
    /** Stay on it, stopped, as for any item whose source does not pass failures over. */
    Stay,

    /** Load it again where it was, its source having let go of an address that may have run out. */
    Retry,

    /** Pass it over for the next. */
    Next,
}

/**
 * How the service tells the screens that a song was passed over: in its session extras, the
 * song's title and the id of the item that was current right after, so the line shows only
 * while that item is.
 */
internal object PassedOver {
    const val TITLE = "zune.passedOver.title"
    const val AT = "zune.passedOver.at"
}

/** The small decisions between the player's numbers and what screens show, kept testable. */
internal object PlaybackRules {
    /**
     * Playing only while sound is actually coming out. Waiting for data counts as buffering
     * only when the owner asked to play; a paused, ready player is paused, and so is one held
     * back by another app taking audio focus.
     */
    fun playState(playbackState: Int, playWhenReady: Boolean, isPlaying: Boolean): PlayState = when {
        isPlaying -> PlayState.Playing
        playbackState == Player.STATE_IDLE -> PlayState.Idle
        playbackState == Player.STATE_ENDED -> PlayState.Ended
        playbackState == Player.STATE_BUFFERING && playWhenReady -> PlayState.Buffering
        else -> PlayState.Paused
    }

    /**
     * Decided on what the owner asked for, not on whether sound is coming out: a player that
     * is buffering, or held back by another app's audio focus, still means to play, so the
     * press pauses it. Otherwise the press would do nothing and sound would start once the
     * data arrived or focus came back.
     */
    fun playPauseAction(playbackState: Int, playWhenReady: Boolean, itemCount: Int): PlayPauseAction = when {
        itemCount == 0 -> PlayPauseAction.Nothing
        isOngoing(playbackState, playWhenReady, itemCount) -> PlayPauseAction.Pause
        else -> PlayPauseAction.Play
    }

    /**
     * Whether the owner means music to be playing now. A queue that has run to its end still
     * has play asked for, but nothing more will be heard, so it is not ongoing.
     */
    fun isOngoing(playbackState: Int, playWhenReady: Boolean, itemCount: Int): Boolean =
        itemCount > 0 && playWhenReady && playbackState != Player.STATE_IDLE && playbackState != Player.STATE_ENDED

    fun repeatMode(playerMode: Int): RepeatMode = when (playerMode) {
        Player.REPEAT_MODE_ONE -> RepeatMode.One
        Player.REPEAT_MODE_ALL -> RepeatMode.All
        else -> RepeatMode.Off
    }

    fun playerRepeatMode(mode: RepeatMode): Int = when (mode) {
        RepeatMode.Off -> Player.REPEAT_MODE_OFF
        RepeatMode.One -> Player.REPEAT_MODE_ONE
        RepeatMode.All -> Player.REPEAT_MODE_ALL
    }

    /**
     * Where "play next" inserts: right after the current item, or at the start of an empty
     * queue. This is a queue position; with shuffle on, the player's shuffle order puts new
     * items at a random point, so they are not necessarily heard next.
     */
    fun playNextIndex(queueSize: Int, currentIndex: Int): Int =
        if (queueSize == 0 || currentIndex < 0) 0 else (currentIndex + 1).coerceAtMost(queueSize)

    /**
     * The queue places heard after [current], in the order the player will play them. [next]
     * is the player's own step from one place to the next, in its shuffle order when shuffle
     * is on, and answers [C.INDEX_UNSET] past the end. The walk stops at [count] places, at
     * the end, or when it comes back round to a place already passed, as a short queue that
     * repeats does.
     */
    fun upNextPlaces(current: Int, count: Int, next: (Int) -> Int): List<Int> {
        if (current < 0) return emptyList()
        val places = ArrayList<Int>(count)
        var at = current
        while (places.size < count) {
            at = next(at)
            if (at == C.INDEX_UNSET || at == current || at in places) break
            places += at
        }
        return places
    }

    /**
     * The repeat mode to walk the queue with when looking ahead. Repeating one song still
     * moves on to the next song when the owner skips, so looking ahead treats it as off, the
     * same way the player's own skip does.
     */
    fun lookAheadRepeatMode(playerMode: Int): Int =
        if (playerMode == Player.REPEAT_MODE_ONE) Player.REPEAT_MODE_OFF else playerMode

    /** Whether an item is a video, by the media type it was queued with. */
    fun isVideo(mediaType: Int?): Boolean = mediaType == MediaMetadata.MEDIA_TYPE_VIDEO

    /** Whether an item is spoken word, an audiobook or a podcast episode, by the media type it was queued with. */
    fun isSpoken(mediaType: Int?): Boolean =
        mediaType == MediaMetadata.MEDIA_TYPE_AUDIO_BOOK || mediaType == MediaMetadata.MEDIA_TYPE_PODCAST_EPISODE

    /**
     * What the player tells the system it is playing: a film's sound for video, speech for
     * spoken word, music otherwise. Speech pauses through a short interruption, such as a
     * navigation prompt, where music would only play on quieter, so no words are missed.
     */
    fun contentType(mediaType: Int?): Int = when {
        isVideo(mediaType) -> C.AUDIO_CONTENT_TYPE_MOVIE
        isSpoken(mediaType) -> C.AUDIO_CONTENT_TYPE_SPEECH
        else -> C.AUDIO_CONTENT_TYPE_MUSIC
    }

    /**
     * Whether next is offered whatever the player says: while [spoken] word plays next steps on
     * within the item, so it works wherever stepping on does ([canSeekForward]), the last item
     * of a queue and a book queued alone included.
     */
    fun offersSpokenNext(spoken: Boolean, canSeekForward: Boolean): Boolean = spoken && canSeekForward

    /**
     * Whether an item the player just moved to must first be taken to where the owner left it,
     * as its source knows it now. Only spoken word remembers a place, and only when nobody chose
     * one: the queue moving on by itself or a skip to an item from its start, or any change of
     * queue that lands on an item whose start the owner did not name ([placed]): a new queue
     * played "from where it was left", which starts at a list's copy of the place that may be
     * older than the source's, or the next item after the current one is taken out. A new queue
     * that names its start (from the start, from a chapter) is left alone.
     */
    fun resumesOnArrival(spoken: Boolean, transitionReason: Int, positionMs: Long, placed: Boolean): Boolean = spoken && when (transitionReason) {
        Player.MEDIA_ITEM_TRANSITION_REASON_AUTO, Player.MEDIA_ITEM_TRANSITION_REASON_SEEK -> positionMs < UNPLACED_MS
        Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED -> !placed
        else -> false
    }

    /**
     * Whether the place the source answered with ([resumeMs]) should move the item, which arrived
     * at [arrivedMs] and is at [positionMs] now: there is an answer (the start is one, for an
     * item begun again or finished elsewhere since a list was read), it is not where the item
     * already is, and the owner has neither moved meanwhile nor heard so much that a jump would
     * surprise them more than help.
     */
    fun movesToResume(arrivedMs: Long, positionMs: Long, resumeMs: Long?): Boolean =
        resumeMs != null && positionMs - arrivedMs in 0 until LATE_RESUME_MS && kotlin.math.abs(resumeMs - positionMs) > SAME_PLACE_MS

    /** How near its start an arrived item must be to count as not placed by anyone. */
    const val UNPLACED_MS = 3_000L

    /** How long after arriving a place that answered late may still move the item. */
    const val LATE_RESUME_MS = 15_000L

    /** How near the item already is to the answered place for a jump to be not worth it. */
    const val SAME_PLACE_MS = 2_000L

    /**
     * Whether a queue is spoken word only, which plays in order and once: shuffle and repeat
     * set for music would otherwise jumble a podcast's episodes or loop a book.
     */
    fun isSpokenQueue(items: List<Playable>): Boolean = items.isNotEmpty() && items.all(Playable::spoken)

    /** The speed an item plays at: the owner's listening speed for spoken word, normal for anything else. */
    fun speedFor(mediaType: Int?, spokenSpeed: Float): Float = if (isSpoken(mediaType)) spokenSpeed else 1f

    /**
     * Whether a video that is about to play, or playing, must be paused. A video is only seen
     * on its own screen, so it plays only while that screen is in front: a play from the lock
     * screen, the notification, a headset or a car with the screen off or another app on top
     * would bring back its sound with nothing to watch.
     */
    fun holdsVideoBack(currentIsVideo: Boolean, playWhenReady: Boolean, videoInFront: Boolean): Boolean =
        currentIsVideo && playWhenReady && !videoInFront

    /**
     * What closing the player does. A queue still on a video is put back to the music set
     * aside, or emptied when there was none. A queue that is not on a video is music the
     * session kept because it turned the videos down, and stays as it is; unless it is empty,
     * as it is after the service was lost and started again, and then the music comes back.
     */
    fun afterVideo(currentIsVideo: Boolean, queueSize: Int, setAsideSize: Int): AfterVideo = when {
        !currentIsVideo && queueSize > 0 -> AfterVideo.Leave
        setAsideSize > 0 -> AfterVideo.Restore
        currentIsVideo -> AfterVideo.Clear
        else -> AfterVideo.Leave
    }

    /**
     * Whether a player screen's clean-up still applies: only while no videos were started
     * after the ones it holds. Otherwise it would pause, or replace with music, videos that a
     * newer player screen is showing.
     */
    fun isLatestVideoSession(screenSession: Int, latestSession: Int): Boolean = screenSession == latestSession

    /**
     * Which videos a player screen answers for. While it is up it takes on any started since
     * it opened: a second start can land while it is still arriving, and the navigator then
     * keeps this screen instead of opening another, so nobody else would ever close them. From
     * the moment it starts to leave it keeps what it has, so videos started meanwhile belong to
     * the screen they open.
     */
    fun screenVideoSession(held: Int, latest: Int, departing: Boolean): Int = if (departing) held else latest

    /** Whether a queue is music worth putting back after videos: something queued, none of it video. */
    fun isMusicQueue(mediaTypes: List<Int?>): Boolean = mediaTypes.isNotEmpty() && mediaTypes.none(::isVideo)

    /** Width over height as the picture is shown, or zero while its size is not known. */
    fun aspectOf(width: Int, height: Int, pixelRatio: Float): Float =
        if (width <= 0 || height <= 0 || pixelRatio <= 0f) 0f else width * pixelRatio / height

    /** The player says "unknown" with a sentinel; screens get zero instead. */
    fun knownTime(ms: Long): Long = if (ms == C.TIME_UNSET || ms < 0) 0 else ms

    /**
     * Whether moving to a new item means the one before was played to its end: the player
     * moved on by itself, or started the same item again on repeat. Skips, seeks and new
     * queues say nothing about how much was heard.
     */
    fun finishedBy(transitionReason: Int): Boolean =
        transitionReason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO || transitionReason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT

    /** At most this many songs are passed over one after another before the player stops. */
    const val MOST_PASSED_OVER = 5

    /**
     * What to do when the current item fails. An item whose source does not [pass failures
     * over][MediaSource.passesOver] stays where it failed, as it always has. One whose source
     * does is loaded once more when it has not been yet and its source let go of an address
     * ([forget], asked only then), else passed over for the next, when there is one and fewer than
     * [MOST_PASSED_OVER] were passed over in a row without anything playing between: a queue with
     * nothing playable in it stops rather than running through itself for ever.
     */
    fun onFailure(passesOver: Boolean, retried: Boolean, forget: () -> Boolean, passedInARow: Int, hasNext: Boolean): OnFailure = when {
        !passesOver -> OnFailure.Stay
        !retried && forget() -> OnFailure.Retry
        hasNext && passedInARow < MOST_PASSED_OVER -> OnFailure.Next
        else -> OnFailure.Stay
    }

    /**
     * The repeat mode to find the item after a failed one with: repeating one song would only
     * find the same song again, so it counts as off, as it does for a skip.
     */
    fun repeatForNext(playerMode: Int): Int = if (playerMode == Player.REPEAT_MODE_ONE) Player.REPEAT_MODE_OFF else playerMode

    /**
     * The places in the queue to take out when the sources in [gone] leave, highest first so each
     * removal leaves the places still to come where they were. The item at [current] stays: the
     * player is stopped on it instead, so what was playing does not change under the owner.
     */
    fun placesOfGone(sources: List<String?>, gone: Set<String>, current: Int): List<Int> =
        sources.indices.filter { it != current && sources[it] in gone }.sortedDescending()

    /** Index checks the player would otherwise answer with an exception. */
    fun validIndex(index: Int, queueSize: Int) = index in 0 until queueSize
}
