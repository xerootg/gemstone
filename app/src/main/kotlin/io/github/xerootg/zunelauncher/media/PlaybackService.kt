package io.github.xerootg.zunelauncher.media

import android.app.PendingIntent
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import io.github.xerootg.zunelauncher.MainActivity

/**
 * Owns the player so music keeps going with the launcher in the background. Media3 shows the
 * media notification, takes lock-screen and headset buttons, and keeps the service in the
 * foreground while something plays.
 */
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        // Music for every item, videos included: the player holds one set of attributes. The
        // video player should switch to movie content when it starts a video.
        val attributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()
        val player = ExoPlayer.Builder(this)
            // True hands audio focus to the player: it ducks, pauses for calls and resumes after.
            .setAudioAttributes(attributes, true)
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
        session = MediaSession.Builder(this, player)
            .setSessionActivity(openApp)
            .setCallback(SessionCallback())
            .build()
    }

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
        super.onDestroy()
    }

    private inner class SessionCallback : MediaSession.Callback {
        // No onConnect override: Media3 already gives apps that are not this one or part of the
        // system read-only access, so nothing else can choose what this service plays.
        // "Trusted" also covers any app with an enabled notification listener: it can queue
        // items with any URI and read each queued item's URI. Keep credentials out of playable
        // URIs, or add a check here before a server source does otherwise.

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
