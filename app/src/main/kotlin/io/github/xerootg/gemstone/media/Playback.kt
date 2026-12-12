package io.github.xerootg.gemstone.media

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.os.Looper
import android.util.Log
import android.view.Surface
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The one object screens use for playback: state to read and commands to send. It talks to
 * [PlaybackService] through a Media3 controller, connecting on the first command or on
 * [connect], so the service does not start until something is played or shown.
 *
 * Commands may be called from any thread; they run on the main thread in the order given,
 * including those sent while the connection is still being made.
 */
class Playback(private val context: Context) {
    private val main = ContextCompat.getMainExecutor(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var connecting: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private val pending = ArrayList<(MediaController) -> Unit>()
    private var ticker: Job? = null
    private var startWait: Job? = null

    private val _current = MutableStateFlow<Playable?>(null)
    val current: StateFlow<Playable?> = _current

    // From a play command until the player reports an item, or a few seconds pass without one,
    // so a screen can tell "about to play" from "nothing to play" while the service starts.
    private val _starting = MutableStateFlow(false)
    val starting: StateFlow<Boolean> = _starting

    private val _state = MutableStateFlow(PlayState.Idle)
    val state: StateFlow<PlayState> = _state

    /**
     * Whether the owner means something to be playing, heard or not: true while buffering or
     * held back by another app's audio focus. A play/pause button shows pause while this is
     * true, since that is what [playPause] will do.
     */
    private val _ongoing = MutableStateFlow(false)
    val ongoing: StateFlow<Boolean> = _ongoing

    /** Whether the player gave up on the current item, as on a file it cannot decode. */
    private val _failed = MutableStateFlow(false)
    val failed: StateFlow<Boolean> = _failed

    /**
     * The title of a song just passed over because it cannot be played right now, while the item
     * the player moved on to is current; null otherwise.
     */
    private val _passedOver = MutableStateFlow<String?>(null)
    val passedOver: StateFlow<String?> = _passedOver

    // The last song passed over and the item that was current right after, as the service said,
    // until it says the line no longer applies.
    private var passed: Pair<String, String>? = null

    private val _position = MutableStateFlow(0L)
    val positionMs: StateFlow<Long> = _position

    private val _duration = MutableStateFlow(0L)
    val durationMs: StateFlow<Long> = _duration

    /** In the order items were queued; with shuffle on the player picks from it at random. */
    private val _queue = MutableStateFlow<List<Playable>>(emptyList())
    val queue: StateFlow<List<Playable>> = _queue

    /** Index into [queue] of the current item, or -1 when the queue is empty. */
    private val _currentIndex = MutableStateFlow(-1)
    val currentIndex: StateFlow<Int> = _currentIndex

    /**
     * The few items after the current one, in the order the player will play them: with
     * shuffle on that is its shuffle order, not [queue] order.
     */
    private val _upNext = MutableStateFlow<List<Playable>>(emptyList())
    val upNext: StateFlow<List<Playable>> = _upNext

    /**
     * Whether an item comes before the current one in the order the player walks, with shuffle
     * and repeat as they are. Repeating one song counts as off here, as it does for a skip.
     */
    private val _hasPrevious = MutableStateFlow(false)
    val hasPrevious: StateFlow<Boolean> = _hasPrevious

    private val _shuffle = MutableStateFlow(false)
    val shuffle: StateFlow<Boolean> = _shuffle

    private val _repeat = MutableStateFlow(RepeatMode.Off)
    val repeat: StateFlow<RepeatMode> = _repeat

    /** Width over height of the video playing, or zero when none is or its size is not known yet. */
    private val _videoAspect = MutableStateFlow(0f)
    val videoAspect: StateFlow<Float> = _videoAspect

    // What videos replaced, to be put back when they stop. Lives here rather than in the service
    // because only this app's video screen starts and stops videos. Like the two below, it
    // outlives a lost connection, so the player screen carries on once it is made again.
    private var setAside: SetAside? = null

    // Goes up with every [playVideos], counted at the call so a player screen opened right
    // after it sees its own number; see [videoSession].
    private val _videoSession = MutableStateFlow(0)

    // Whether the video screen is in front; see [setVideoInFront].
    private var videoInFront = false

    // The surface the video screen handed over, to hand over again after a reconnect.
    private var videoSurface: Surface? = null

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            holdVideoBack(player)
            sync(player, events.contains(Player.EVENT_TIMELINE_CHANGED))
        }
    }

    /** Starts the connection early, so a now-playing screen shows state without a command. */
    fun connect() {
        if (!onMain { connect() }) return
        if (connecting != null) return
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, token)
            .setListener(object : MediaController.Listener {
                override fun onDisconnected(controller: MediaController) = drop(keepVideo = true)

                override fun onExtrasChanged(controller: MediaController, extras: Bundle) {
                    heardPassedOver(extras)
                    sync(controller, timelineChanged = false)
                }
            })
            .buildAsync()
        connecting = future
        future.addListener({ connected(future) }, main)
    }

    // Set while a shuffle's songs are being gathered, so a second tap does not start another.
    private var gathering = false

    // Counts every request that replaces the queue, so a shuffle still gathering can tell it has
    // been overtaken.
    private val queueRequests = Overtaken()

    /**
     * Goes up each time the queue is asked to be replaced: a play, a shuffle, videos. Adding to
     * the queue leaves it be. A mix reads it to tell its own queue from one the owner chose.
     */
    val plays: StateFlow<Long> = queueRequests.latest

    /**
     * Gathers the songs [load] returns off the main thread and plays them shuffled. It runs in
     * playback's own scope, not the asking screen's, so leaving that screen while a large
     * library is still being read does not drop the shuffle. A call made while one is still
     * gathering is ignored, and the songs are dropped if anything else was played meanwhile.
     */
    fun shuffle(load: suspend () -> List<Playable>) {
        if (gathering) return
        gathering = true
        val asked = queueRequests.ask()
        scope.launch {
            try {
                val songs = withContext(Dispatchers.Default) { load().shuffled() }
                if (queueRequests.isLatest(asked)) play(songs)
            } finally {
                gathering = false
            }
        }
    }

    /**
     * Plays [items] from [startIndex], [startMs] into that item. Spoken word plays in order and
     * once, so shuffle and repeat are turned off for it; see [PlaybackRules.isSpokenQueue].
     * [resume] says [startMs] is where a list last saw the owner leave it, which the player
     * corrects from the source, whose place may be newer; without it the start was chosen and
     * is kept. The other items carry no choice, so each is taken to where it was left.
     */
    fun play(items: List<Playable>, startIndex: Int = 0, startMs: Long = 0, resume: Boolean = false) {
        if (items.isEmpty()) return
        queueRequests.ask()
        _starting.value = true
        // The session may turn the items down, or never be reached at all, and then no item ever
        // appears: stop waiting after a while so the screen says nothing is playing. Counted from
        // the command, not from the connection, which may never come.
        startWait?.cancel()
        startWait = scope.launch {
            delay(START_WAIT_MS)
            _starting.value = false
        }
        val spoken = PlaybackRules.isSpokenQueue(items)
        val start = startIndex.coerceIn(items.indices)
        val queued = items.mapIndexed { at, item -> item.toMediaItem(placed = !resume && at == start) }
        command {
            // A new queue starts with nothing passed over, even should it begin with the same song.
            passed = null
            if (spoken) {
                it.shuffleModeEnabled = false
                it.repeatMode = Player.REPEAT_MODE_OFF
            }
            it.setMediaItems(queued, start, startMs.coerceAtLeast(0))
            it.prepare()
            it.play()
        }
    }

    /**
     * Plays [items] from [startIndex] as videos, in order, with shuffle and repeat off, the first
     * from [startMs] in (where the owner left off, say). Whatever
     * music was queued is put aside with its place and its shuffle and repeat, for [closeVideo]
     * to put back. Playing more videos while videos play keeps the music that was put aside first.
     */
    fun playVideos(items: List<Video>, startIndex: Int = 0, startMs: Long = 0) {
        if (items.isEmpty()) return
        queueRequests.ask()
        _videoSession.update { it + 1 }
        command {
            if (setAside == null) setAside = setAsideFrom(it)
            // The player is opening; its screen says so too once it is up, but the play below
            // may reach the player before that and must not be undone.
            videoInFront = true
            it.shuffleModeEnabled = false
            it.repeatMode = Player.REPEAT_MODE_OFF
        }
        play(items, startIndex, startMs)
    }

    /**
     * Which [playVideos] is the latest. A player screen follows it until it starts to leave and
     * passes the number it holds to [closeVideo] and [setVideoInFront], so a screen that goes
     * after newer videos were started cannot pause them or put the music back over them; see
     * [PlaybackRules.screenVideoSession].
     */
    val videoSession: StateFlow<Int> = _videoSession

    /**
     * Stops the video and puts back what [playVideos] put aside: the music queue returns paused
     * where it was left, with its shuffle and repeat, or the queue is emptied when there was no
     * music. See [PlaybackRules.afterVideo] for a queue that is not on a video. Does nothing
     * once [session] is no longer the latest.
     */
    fun closeVideo(session: Int) = command {
        if (!PlaybackRules.isLatestVideoSession(session, _videoSession.value)) return@command
        val saved = setAside
        setAside = null
        val video = isVideo(it)
        if (video) it.pause()
        when (PlaybackRules.afterVideo(video, it.mediaItemCount, saved?.items?.size ?: 0)) {
            AfterVideo.Restore -> saved?.let { music ->
                it.setMediaItems(music.items, music.index, music.positionMs)
                it.prepare()
            }
            AfterVideo.Clear -> {
                it.stop()
                it.clearMediaItems()
            }
            AfterVideo.Leave -> Unit
        }
        // Even when the queue is left alone, [playVideos] already turned these off.
        if (saved != null) {
            it.shuffleModeEnabled = saved.shuffle
            it.repeatMode = saved.repeat
        }
    }

    /**
     * The video screen says whether it is in front: true while it is started, false once it
     * stops or goes. While it is not, a video is kept paused whoever asks it to play, so its
     * sound never carries on with nothing on screen; see [PlaybackRules.holdsVideoBack]. Does
     * nothing once [session] is no longer the latest.
     */
    fun setVideoInFront(inFront: Boolean, session: Int) = command {
        if (!PlaybackRules.isLatestVideoSession(session, _videoSession.value)) return@command
        videoInFront = inFront
        holdVideoBack(it)
    }

    /** Shows the playing video on [surface]. The screen that owns the surface calls this. */
    fun setVideoSurface(surface: Surface) = command {
        videoSurface = surface
        it.setVideoSurface(surface)
    }

    /** Lets go of [surface] if it is still the one in use, before it is destroyed. */
    fun clearVideoSurface(surface: Surface) = command {
        if (videoSurface === surface) videoSurface = null
        it.clearVideoSurface(surface)
    }

    fun pause() = command { it.pause() }

    fun playPause() = command {
        when (PlaybackRules.playPauseAction(it.playbackState, it.playWhenReady, it.mediaItemCount)) {
            PlayPauseAction.Pause -> it.pause()
            PlayPauseAction.Nothing -> Unit
            PlayPauseAction.Play -> {
                if (it.playbackState == Player.STATE_IDLE) it.prepare()
                // At the end of the queue, play means start the current item again.
                if (it.playbackState == Player.STATE_ENDED) it.seekToDefaultPosition()
                it.play()
            }
        }
    }

    /**
     * On to the next item; within spoken word, on a few seconds instead. The jump is asked for as
     * itself rather than as next, which the player does not offer on a last or only item.
     */
    fun next() = command { if (isSpoken(it)) it.seekForward() else it.seekToNext() }

    /**
     * Back to the previous item, or to the start of this one when it is a few seconds in; within
     * spoken word, back a few seconds instead.
     */
    fun previous() = command { if (isSpoken(it)) it.seekBack() else it.seekToPrevious() }

    fun seek(positionMs: Long) = command { it.seekTo(positionMs.coerceAtLeast(0)) }

    /** Moves to the queue item at [index], from its start; [start] also plays it if paused. */
    fun skipTo(index: Int, start: Boolean = true) = command {
        if (PlaybackRules.validIndex(index, it.mediaItemCount)) {
            it.seekToDefaultPosition(index)
            if (it.playbackState == Player.STATE_IDLE) it.prepare()
            if (start) it.play()
        }
    }

    fun addToQueue(items: List<Playable>) {
        if (items.isNotEmpty()) command { it.addMediaItems(items.map { item -> item.toMediaItem() }) }
    }

    /** Inserts after the current item in queue order; see [PlaybackRules.playNextIndex] for shuffle. */
    fun playNext(items: List<Playable>) {
        if (items.isEmpty()) return
        command {
            val at = PlaybackRules.playNextIndex(it.mediaItemCount, it.currentMediaItemIndex)
            it.addMediaItems(at, items.map { item -> item.toMediaItem() })
        }
    }

    fun removeFromQueue(index: Int) = command {
        if (PlaybackRules.validIndex(index, it.mediaItemCount)) it.removeMediaItem(index)
    }

    /**
     * Stops and empties the queue, so nothing is left playing or paused. It counts as replacing
     * the queue, so a shuffle still gathering drops its songs rather than filling it again.
     */
    fun clearQueue() {
        queueRequests.ask()
        command {
            it.stop()
            it.clearMediaItems()
        }
    }

    fun move(from: Int, to: Int) = command {
        if (PlaybackRules.validIndex(from, it.mediaItemCount) && PlaybackRules.validIndex(to, it.mediaItemCount)) {
            it.moveMediaItem(from, to)
        }
    }

    fun setShuffle(enabled: Boolean) = command { it.shuffleModeEnabled = enabled }

    /**
     * Plays spoken word at [speed] from now on, the current item included when it is spoken
     * word. The owner's choice is kept in the preferences by the caller; the service applies it
     * to each spoken item as it starts.
     */
    fun setSpokenSpeed(speed: Float) = command {
        if (PlaybackRules.isSpoken(it.currentMediaItem?.mediaMetadata?.mediaType)) it.setPlaybackSpeed(speed)
    }

    fun setRepeat(mode: RepeatMode) = command { it.repeatMode = PlaybackRules.playerRepeatMode(mode) }

    /** Lets go of the service. Playback that was started carries on there until it stops. */
    fun release() {
        if (!onMain { release() }) return
        val future = connecting
        pending.clear()
        drop(keepVideo = false)
        future?.let(MediaController::releaseFuture)
    }

    private fun command(block: (MediaController) -> Unit) {
        if (!onMain { command(block) }) return
        val ready = controller
        if (ready != null) {
            block(ready)
        } else {
            pending += block
            connect()
        }
    }

    private fun connected(future: ListenableFuture<MediaController>) {
        if (connecting !== future) return // released while connecting
        val ready = try {
            future.get()
        } catch (e: Exception) {
            Log.w(TAG, "cannot reach the playback service; dropping ${pending.size} commands", e)
            connecting = null
            pending.clear()
            _starting.value = false
            return
        }
        controller = ready
        heardPassedOver(ready.sessionExtras)
        ready.addListener(listener)
        videoSurface?.let(ready::setVideoSurface)
        holdVideoBack(ready)
        sync(ready, timelineChanged = true)
        val queued = pending.toList()
        pending.clear()
        queued.forEach { it(ready) }
    }

    private fun sync(player: Player, timelineChanged: Boolean) {
        if (timelineChanged) {
            // Only this app can put items in the queue, so every item reads back.
            _queue.value = (0 until player.mediaItemCount).mapNotNull { player.getMediaItemAt(it).toPlayable() }
        }
        val current = player.currentMediaItem?.toPlayable()
        _current.value = current
        if (current != null) {
            _starting.value = false
            startWait?.cancel()
            startWait = null
        }
        _currentIndex.value = if (player.mediaItemCount == 0) -1 else player.currentMediaItemIndex
        _state.value = PlaybackRules.playState(player.playbackState, player.playWhenReady, player.isPlaying)
        _ongoing.value = PlaybackRules.isOngoing(player.playbackState, player.playWhenReady, player.mediaItemCount)
        _failed.value = player.playerError != null
        _passedOver.value = passed?.takeIf { it.second == player.currentMediaItem?.mediaId }?.first
        _position.value = PlaybackRules.knownTime(player.currentPosition)
        _duration.value = PlaybackRules.knownTime(player.duration).takeIf { it > 0 } ?: current?.durationMs ?: 0
        _shuffle.value = player.shuffleModeEnabled
        _repeat.value = PlaybackRules.repeatMode(player.repeatMode)
        _upNext.value = upNextOf(player)
        _hasPrevious.value = player.hasPreviousMediaItem()
        _videoAspect.value = player.videoSize.let { PlaybackRules.aspectOf(it.width, it.height, it.pixelWidthHeightRatio) }
        tick(player.isPlaying)
    }

    private fun holdVideoBack(player: Player) {
        if (PlaybackRules.holdsVideoBack(isVideo(player), player.playWhenReady, videoInFront)) player.pause()
    }

    private fun isVideo(player: Player) = PlaybackRules.isVideo(player.currentMediaItem?.mediaMetadata?.mediaType)

    private fun isSpoken(player: Player) = PlaybackRules.isSpoken(player.currentMediaItem?.mediaMetadata?.mediaType)

    private fun setAsideFrom(player: Player): SetAside {
        val items = (0 until player.mediaItemCount).map(player::getMediaItemAt)
        val music = PlaybackRules.isMusicQueue(items.map { it.mediaMetadata.mediaType })
        return SetAside(
            items = if (music) items else emptyList(),
            index = player.currentMediaItemIndex,
            positionMs = PlaybackRules.knownTime(player.currentPosition),
            shuffle = player.shuffleModeEnabled,
            repeat = player.repeatMode,
        )
    }

    // The timeline carries the player's shuffle order, so walking it gives the real order.
    private fun upNextOf(player: Player): List<Playable> {
        val timeline = player.currentTimeline
        if (timeline.isEmpty) return emptyList()
        val repeat = PlaybackRules.lookAheadRepeatMode(player.repeatMode)
        val shuffle = player.shuffleModeEnabled
        val queue = _queue.value
        return PlaybackRules.upNextPlaces(player.currentMediaItemIndex, UP_NEXT) {
            timeline.getNextWindowIndex(it, repeat, shuffle)
        }.mapNotNull(queue::getOrNull)
    }

    // The player reports position only when asked, so ask while it moves and stop when it does not.
    private fun tick(playing: Boolean) {
        if (!playing) {
            ticker?.cancel()
            ticker = null
        } else if (ticker == null) {
            ticker = scope.launch {
                while (isActive) {
                    delay(TICK_MS)
                    controller?.let { _position.value = PlaybackRules.knownTime(it.currentPosition) }
                }
            }
        }
    }

    /**
     * Forgets the controller and everything read from it. [keepVideo] keeps what the video
     * screen set up, for a connection that was lost while it may still be up.
     */
    private fun drop(keepVideo: Boolean) {
        controller?.removeListener(listener)
        controller = null
        connecting = null
        tick(false)
        startWait?.cancel()
        startWait = null
        _current.value = null
        _starting.value = false
        _state.value = PlayState.Idle
        _ongoing.value = false
        _failed.value = false
        _passedOver.value = null
        _position.value = 0
        _duration.value = 0
        _queue.value = emptyList()
        _upNext.value = emptyList()
        _hasPrevious.value = false
        _currentIndex.value = -1
        _shuffle.value = false
        _repeat.value = RepeatMode.Off
        _videoAspect.value = 0f
        if (!keepVideo) {
            setAside = null
            videoInFront = false
            videoSurface = null
        }
    }

    private fun heardPassedOver(extras: Bundle) {
        val title = extras.getString(PassedOver.TITLE)
        val at = extras.getString(PassedOver.AT)
        // The service empties its extras once the line no longer applies.
        passed = if (title != null && at != null) title to at else null
    }

    /** True when already on the main thread; otherwise posts [again] there and returns false. */
    private inline fun onMain(crossinline again: () -> Unit): Boolean {
        if (Looper.myLooper() == Looper.getMainLooper()) return true
        main.execute { again() }
        return false
    }

    /** A queue, its place and its modes, as they were before videos replaced them. */
    private class SetAside(val items: List<MediaItem>, val index: Int, val positionMs: Long, val shuffle: Boolean, val repeat: Int)

    private companion object {
        const val TAG = "Playback"
        const val TICK_MS = 250L
        const val UP_NEXT = 3
        const val START_WAIT_MS = 5_000L
    }
}
