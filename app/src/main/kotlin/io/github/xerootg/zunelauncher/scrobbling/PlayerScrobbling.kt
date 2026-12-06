package io.github.xerootg.zunelauncher.scrobbling

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.os.SystemClock
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import io.github.xerootg.zunelauncher.media.PlaybackRules
import io.github.xerootg.zunelauncher.media.toPlayable
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.plus
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/**
 * Scrobbling inside the playback service, for as long as it lives: reads the [player] on every
 * change it reports and on the service's own once-a-second look while playing ([look]), so it
 * adds no timer of its own, and works with the launcher in the background. While scrobbling is
 * off, or nothing plays, it makes no call and wakes nothing.
 *
 * Listens left waiting are sent when the phone has a connection: the network is listened to
 * only while some wait and could be sent, and the system tells it of a connection at once if
 * there is one, which is also how they go out as the service starts. After a batch that went
 * with no answer, only a new connection or the next listen sends again (see [ListenSender.flushOnConnection]):
 * the first answer to a registration is no change only when it names the connection that was
 * already up at registration; registered while offline, the connection that later appears is new.
 */
class PlayerScrobbling(context: Context, private val player: Player, scrobbling: Scrobbling, parent: CoroutineScope) : Player.Listener {
    // Scrobbling going wrong (storage full, the key store refusing) must never stop the music;
    // only the kind of error is logged, never what was playing.
    private val scope = parent + CoroutineExceptionHandler { _, e -> Log.w(TAG, "scrobbling failed: ${e.javaClass.simpleName}") }
    private val sender = scrobbling.sender
    private val scrobbler = Scrobbler(scrobbling.settings, sender, scope)
    private val network = context.getSystemService(ConnectivityManager::class.java)

    // Which play of the current item this is: a new number each time the player arrives at an
    // item (a repeat of the same song included), after the queue plays to its end, and when a
    // song that has counted is taken back to its start.
    private var play = 0L
    private var seen: PlayedItem? = null
    private var listening = false
    private var closed = false

    // The connection that was up when the callback was registered, until the system first
    // answers: an answer naming it is no change, so it does not flush again after a batch that
    // went with no answer. Any other network, or any later answer, is the phone moving to a new
    // connection; registered while offline this is null, so the first connection is new too.
    private var upAtRegistration: Network? = null

    private val connected = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            val changed = synchronized(this@PlayerScrobbling) { (network != upAtRegistration).also { upAtRegistration = null } }
            scope.launch { sender.flushOnConnection(changed) }
        }
    }

    init {
        player.addListener(this)
        val settings = scrobbling.settings
        scope.launch {
            scrobbling.queue.load()
            val worthSending = combine(scrobbling.queue.count, settings.on, settings.signedIn, settings.refused, settings.stuck) { waiting, on, account, refused, stuck ->
                waiting > 0 && on && account != null && !refused && stuck == null
            }
            combine(worthSending, sender.busy, ::Pair).distinctUntilChanged().collect { (wanted, busy) -> listenToNetwork(wanted, busy) }
        }
        // A choice changed while the song is paused is looked at then, on the player's thread, so
        // a source switched off and on again while nothing plays still starts its count afresh.
        // Wakes only when a choice changes.
        scope.launch(Dispatchers.Main.immediate) {
            combine(settings.on, settings.picked, settings.signedIn) { _, _, _ -> }.drop(1).collect { if (!closed) look() }
        }
    }

    /** Looks at the player now; the service calls it every second or so while playing. */
    fun look() {
        val item = player.currentMediaItem?.let(::playedItem)
        seen = item
        scrobbler.look(item, play, player.isPlaying, !player.playWhenReady, SystemClock.elapsedRealtime(), System.currentTimeMillis())
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = nextPlay()

    override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
        val sameItem = oldPosition.mediaItemIndex == newPosition.mediaItemIndex
        if (reason == Player.DISCONTINUITY_REASON_SEEK && sameItem && scrobbler.startsAgain(play, newPosition.positionMs)) nextPlay()
    }

    // The play left gets the time heard up to now, then a new one starts.
    private fun nextPlay() {
        scrobbler.look(seen, play, false, false, SystemClock.elapsedRealtime(), System.currentTimeMillis())
        play++
        look()
    }

    override fun onEvents(player: Player, events: Player.Events) {
        look()
        if (events.contains(Player.EVENT_PLAYBACK_STATE_CHANGED) && player.playbackState == Player.STATE_ENDED) {
            // Playing again from here plays the song again.
            play++
            look()
        }
    }

    /** Stops listening to the player and the network; the service is going. A song that has just been heard enough still counts. */
    fun close() {
        look()
        player.removeListener(this)
        synchronized(this) { closed = true }
        listenToNetwork(false, false)
    }

    // Never again once closed: the look in close can queue a listen and ask for the network
    // before the service's scope ends, and nothing would let go of it then. Not taken up while a
    // flush is [busy]: a listen just heard is already being sent, and the system's answer would
    // only start a second, empty flush; if some still wait once it ends, it is taken up then.
    @Synchronized
    private fun listenToNetwork(wanted: Boolean, busy: Boolean) {
        val want = wanted && !closed
        if (want == listening || (want && busy)) return
        if (want) {
            // The system can refuse (too many callbacks in this app); then waiting listens go
            // with the next one heard, and this is tried again when the wanting next changes.
            upAtRegistration = network.activeNetwork
            if (runCatching { network.registerDefaultNetworkCallback(connected) }.isFailure) return
        } else {
            runCatching { network.unregisterNetworkCallback(connected) }
        }
        // Only once the system took the change: a refused registration leaves nothing to undo.
        listening = want
    }

    // What a queued item says of itself; null for a video, or anything this app did not queue.
    private fun playedItem(item: MediaItem): PlayedItem? {
        val type = item.mediaMetadata.mediaType
        if (PlaybackRules.isVideo(type)) return null
        val playable = item.toPlayable() ?: return null
        val kind = when (type) {
            MediaMetadata.MEDIA_TYPE_PODCAST_EPISODE -> Reported.Podcast
            MediaMetadata.MEDIA_TYPE_AUDIO_BOOK -> Reported.Audiobook
            else -> Reported.Music
        }
        // The source may not know the length; the player does once the item has loaded.
        val length = playable.durationMs.takeIf { it > 0 } ?: player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0
        return PlayedItem(playable.id.source, kind, playable.title, playable.subtitle, playable.album, length)
    }

    private companion object {
        const val TAG = "Scrobbling"
    }
}
