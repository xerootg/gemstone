package io.github.xerootg.zunelauncher.media

import android.app.PendingIntent
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import io.github.xerootg.zunelauncher.MainActivity
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.scrobbling.PlayerScrobbling
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.util.concurrent.Executors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Owns the player so music keeps going with the launcher in the background. Media3 shows the
 * media notification, takes lock-screen and headset buttons, and keeps the service in the
 * foreground while something plays.
 */
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private var artworkLoader: LateArtworkLoader? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // Asks sources what kind of stream a late item is, off the player's thread. Each ask has a
    // thread of its own, so a slow catalogue lookup does not hold up a server item loading next.
    private val streamTypes = Executors.newCachedThreadPool()
    private var reports: PlayReports? = null

    // Reports go out one at a time in the order they were made: a pause and the stop that
    // follows it in the same moment must reach the server in that order, or it is left showing
    // the item as playing. The queue is closed, not cancelled, with the service, so the stop
    // report sent as it goes still gets out; each report is one call, ended by the HTTP
    // client's timeouts.
    private val outbox = Channel<Pair<MediaId, PlayReport>>(Channel.UNLIMITED)
    private var watching: Job? = null
    private var scrobbling: PlayerScrobbling? = null

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        val app = application as ZuneApp
        // Server tracks are queued with a late address; the real, signed one is made only here,
        // as each starts to load.
        // Redirects between http and https are followed, as the API calls follow them: a
        // server typed as http behind a proxy that moves it to https must play as it lists.
        // A stream's headers (a server's bearer token, say) go with the redirected request too;
        // sources give sign-in headers only for files on their own server, and the servers used
        // here do not send their own files elsewhere. A catalogue's stream carries no sign-in, only
        // the agent its host expects.
        val http = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(NETWORK_TIMEOUT_MS)
            .setReadTimeoutMs(NETWORK_TIMEOUT_MS)
        val loading = ResolvingDataSource.Factory(DefaultDataSource.Factory(this, http), LateStreamResolver(app.library))
        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(LateMediaSourceFactory(DefaultMediaSourceFactory(loading), app.library, streamTypes))
            // True hands audio focus to the player: it ducks, pauses for calls and resumes after.
            .setAudioAttributes(attributesFor(null), true)
            // Pause when headphones are pulled out instead of playing out of the speaker.
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .setSeekBackIncrementMs(SpokenPlayer.BACK_MS)
            .setSeekForwardIncrementMs(SpokenPlayer.FORWARD_MS)
            .build()
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        // The player holds one set of attributes for whatever plays; follow the current item,
        // so a video declares a film's sound and the system treats it as one.
        player.addListener(object : Player.Listener {
            // The item that was current, for telling its source it was played to the end.
            private var heard: MediaItem? = player.currentMediaItem

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                val wanted = attributesFor(mediaItem)
                if (wanted != player.audioAttributes) player.setAudioAttributes(wanted, true)
                // Spoken word plays at the owner's listening speed; music and video never do.
                player.setPlaybackSpeed(PlaybackRules.speedFor(mediaItem?.mediaMetadata?.mediaType, app.prefs.spokenSpeed))
                // Moving on by itself, or starting the same song again on repeat, means the
                // last one played to its end; a skip or a new queue does not.
                if (PlaybackRules.finishedBy(reason)) heard?.let(::reportPlayed)
                heard = mediaItem
                val spoken = PlaybackRules.isSpoken(mediaItem?.mediaMetadata?.mediaType)
                if (mediaItem != null && PlaybackRules.resumesOnArrival(spoken, reason, player.currentPosition, mediaItem.placed)) {
                    resume(mediaItem, player.currentPosition)
                }
            }

            // Takes a book or episode to where the owner left it, as its source remembers it now
            // (see PlaybackRules.resumesOnArrival). The source answers from the listening session
            // opened as the item loaded, so this is quick, and the place is set before the first
            // progress report could tell the server the item is back where it arrived.
            private fun resume(item: MediaItem, arrivedMs: Long) {
                val id = MediaId.decode(item.mediaId) ?: return
                scope.launch {
                    val at = app.library.resumeMs(id)
                    withContext(Dispatchers.Main) {
                        if (at != null && player.currentMediaItem?.mediaId == item.mediaId && PlaybackRules.movesToResume(arrivedMs, player.currentPosition, at)) {
                            player.seekTo(at)
                        }
                    }
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) player.currentMediaItem?.let(::reportPlayed)
            }

            private fun reportPlayed(item: MediaItem) {
                val id = MediaId.decode(item.mediaId) ?: return
                scope.launch { app.library.played(id) }
            }
        })
        player.addListener(PassingOver(player, app.library))
        stopWhenSourceLeaves(player, app.library)
        scrobbling = PlayerScrobbling(this, player, app.scrobbling, scope)
        watchProgress(player, app.library)
        val pictures = LateArtworkLoader(DataSourceBitmapLoader.Builder(this).build(), app.artwork)
        artworkLoader = pictures
        session = MediaSession.Builder(this, SpokenPlayer(player))
            .setBitmapLoader(pictures)
            .setSessionActivity(openApp)
            .setCallback(SessionCallback())
            .build()
    }

    /**
     * Tells each item's source how playing it goes, for servers that remember where it was left:
     * on every change the player reports, and every second while it plays so the position is
     * fresh when the item changes. Reports go out through [outbox]; the player is read on main.
     */
    private fun watchProgress(player: Player, library: MediaSource) {
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            for ((id, report) in outbox) {
                try {
                    library.report(id, report)
                } catch (e: Exception) {
                    // One report going wrong must not stop the ones after it.
                    Log.w("PlaybackService", "a play report failed: ${e.javaClass.simpleName}")
                }
            }
        }
        val sink = PlayReports { id, report -> outbox.trySend(id to report) }
        reports = sink
        fun look() = sink.observe(
            player.currentMediaItem?.mediaId?.let(MediaId::decode),
            PlaybackRules.knownTime(player.currentPosition),
            player.isPlaying,
            !player.playWhenReady,
            SystemClock.elapsedRealtime(),
        )
        player.addListener(object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                look()
                // At the end of the queue nothing more is heard: the last item stopped there.
                if (events.contains(Player.EVENT_PLAYBACK_STATE_CHANGED) &&
                    (player.playbackState == Player.STATE_ENDED || player.playbackState == Player.STATE_IDLE)
                ) {
                    sink.stop()
                }
            }
        })
        watching = CoroutineScope(Dispatchers.Main).launch {
            while (isActive) {
                delay(PROGRESS_LOOK_MS)
                if (player.isPlaying) {
                    look()
                    scrobbling?.look()
                }
            }
        }
    }

    /**
     * Lets go of everything from a source that leaves the library, as a catalogue switched off or
     * an account removed does, so nothing more is read from it. The player is stopped if it is on
     * such an item, and the source's other items leave the queue: the player opens the next item
     * well before the current one ends, and a stream it already opened would otherwise go on
     * reading and then play. Only a source that was there and went counts; servers still joining
     * as the app starts have not left.
     */
    private fun stopWhenSourceLeaves(player: Player, library: CombinedSource) {
        var before = library.names.value
        scope.launch(Dispatchers.Main) {
            library.names.collect { now ->
                val gone = before - now
                before = now
                if (gone.isEmpty()) return@collect
                val sources = List(player.mediaItemCount) { MediaId.decode(player.getMediaItemAt(it).mediaId)?.source }
                val current = player.currentMediaItemIndex
                if (sources.getOrNull(current) in gone) player.stop()
                for (place in PlaybackRules.placesOfGone(sources, gone, current)) player.removeMediaItem(place)
            }
        }
    }

    /**
     * Moves on past a song its source cannot play now, for sources that ask for it: the song is
     * loaded once more if its source let go of an address that may have run out, then passed over
     * for the next, and the screens are told in the session's extras so now playing can say so.
     * Every other item that fails stays where it failed, as before.
     */
    private inner class PassingOver(private val player: Player, private val library: MediaSource) : Player.Listener {
        // The item last loaded again, so it is loaded again only once while it is current, and how
        // many were passed over one after another without anything playing between.
        private var retried: String? = null
        private var passedInARow = 0

        // The item the screens' line is shown with, and whether that is the failed song itself (no
        // next to move on to) rather than the one after it. The line goes once that item is left,
        // or once the failed song itself plays after all.
        private var toldAt: String? = null
        private var toldOnItself = false

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (mediaItem?.mediaId != retried) retried = null
            if (toldAt != null && mediaItem?.mediaId != toldAt) untell()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (!isPlaying) return
            passedInARow = 0
            if (toldOnItself) untell()
        }

        override fun onPlayerError(error: PlaybackException) {
            val item = player.currentMediaItem ?: return
            val id = MediaId.decode(item.mediaId) ?: return
            val index = player.currentMediaItemIndex
            val timeline = player.currentTimeline
            val next = if (timeline.isEmpty) C.INDEX_UNSET else timeline.getNextWindowIndex(index, PlaybackRules.repeatForNext(player.repeatMode), player.shuffleModeEnabled)
            val passesOver = library.passesOver(id)
            when (PlaybackRules.onFailure(passesOver, retried == item.mediaId, { library.forgetStream(id) }, passedInARow, next != C.INDEX_UNSET)) {
                OnFailure.Retry -> {
                    retried = item.mediaId
                    player.prepare()
                }
                OnFailure.Next -> {
                    passedInARow++
                    tell(item, player.getMediaItemAt(next).mediaId)
                    player.seekTo(next, 0)
                    player.prepare()
                }
                // Nothing more to move on to: the line stays on the song itself.
                OnFailure.Stay -> if (passesOver) tell(item, item.mediaId)
            }
        }

        private fun tell(item: MediaItem, at: String) {
            toldAt = at
            toldOnItself = at == item.mediaId
            session?.setSessionExtras(
                Bundle().apply {
                    putString(PassedOver.TITLE, item.mediaMetadata.title?.toString().orEmpty())
                    putString(PassedOver.AT, at)
                },
            )
        }

        private fun untell() {
            toldAt = null
            toldOnItself = false
            session?.setSessionExtras(Bundle())
        }
    }

    private fun attributesFor(item: MediaItem?): AudioAttributes = AudioAttributes.Builder()
        .setUsage(C.USAGE_MEDIA)
        .setContentType(PlaybackRules.contentType(item?.mediaMetadata?.mediaType))
        .build()

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    // The launcher's task is rarely swiped away, but if it is, music that is playing carries on
    // and anything else (paused, never started, or a queue that has played to its end) lets the
    // service go. Pausing first, as Media3 itself does, keeps a half-ready player from starting.
    @OptIn(UnstableApi::class)
    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player
        if (player == null || !PlaybackRules.isOngoing(player.playbackState, player.playWhenReady, player.mediaItemCount)) {
            pauseAllPlayersAndStopSelf()
        }
    }

    override fun onDestroy() {
        watching?.cancel()
        reports?.stop()
        scrobbling?.close()
        outbox.close()
        session?.run {
            player.release()
            release()
        }
        session = null
        artworkLoader?.release()
        streamTypes.shutdown()
        scope.cancel()
        super.onDestroy()
    }

    private companion object {
        const val NETWORK_TIMEOUT_MS = 20_000
        const val PROGRESS_LOOK_MS = 1_000L
    }

    private inner class SessionCallback : MediaSession.Callback {
        // No onConnect override: Media3 already gives apps that are not this one or part of the
        // system read-only access, so nothing else can choose what this service plays.
        // "Trusted" also covers any app with an enabled notification listener: it can queue
        // items with any URI and read each queued item's URI. So server items are queued with a
        // late address that names the item only, and the signed address is made inside the
        // player (LateStreamResolver). Such an app could queue a late address itself and have it
        // played, but never learns the address or the sign-in.

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> {
            // All or nothing: dropping one item would shift the start index onto the wrong song.
            val resolved = mediaItems.map { it.withPlayableUri() ?: return Futures.immediateFailedFuture(IllegalArgumentException("no URI for ${it.mediaId}")) }
            return Futures.immediateFuture(resolved.toMutableList())
        }
    }
}
