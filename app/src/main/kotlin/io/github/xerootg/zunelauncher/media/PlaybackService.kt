package io.github.xerootg.zunelauncher.media

import android.app.PendingIntent
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Owns the player so music keeps going with the launcher in the background. Media3 shows the
 * media notification, takes lock-screen and headset buttons, and keeps the service in the
 * foreground while something plays.
 */
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private var artworkLoader: LateArtworkLoader? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        val app = application as ZuneApp
        // Server tracks are queued with a late address; the real, signed one is made only here,
        // as each starts to load.
        // Redirects between http and https are followed, as the API calls follow them: a
        // server typed as http behind a proxy that moves it to https must play as it lists.
        val http = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(NETWORK_TIMEOUT_MS)
            .setReadTimeoutMs(NETWORK_TIMEOUT_MS)
        val loading = ResolvingDataSource.Factory(DefaultDataSource.Factory(this, http), LateStreamResolver(app.library))
        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(loading))
            // True hands audio focus to the player: it ducks, pauses for calls and resumes after.
            .setAudioAttributes(attributesFor(null), true)
            // Pause when headphones are pulled out instead of playing out of the speaker.
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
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
                // Moving on by itself, or starting the same song again on repeat, means the
                // last one played to its end; a skip or a new queue does not.
                if (PlaybackRules.finishedBy(reason)) heard?.let(::reportPlayed)
                heard = mediaItem
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) player.currentMediaItem?.let(::reportPlayed)
            }

            private fun reportPlayed(item: MediaItem) {
                val id = MediaId.decode(item.mediaId) ?: return
                scope.launch { app.library.played(id) }
            }
        })
        val pictures = LateArtworkLoader(DataSourceBitmapLoader.Builder(this).build(), app.artwork)
        artworkLoader = pictures
        session = MediaSession.Builder(this, player)
            .setBitmapLoader(pictures)
            .setSessionActivity(openApp)
            .setCallback(SessionCallback())
            .build()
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
        session?.run {
            player.release()
            release()
        }
        session = null
        artworkLoader?.release()
        scope.cancel()
        super.onDestroy()
    }

    private companion object {
        const val NETWORK_TIMEOUT_MS = 20_000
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
