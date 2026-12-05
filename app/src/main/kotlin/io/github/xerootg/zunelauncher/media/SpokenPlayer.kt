package io.github.xerootg.zunelauncher.media

import androidx.annotation.OptIn
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import java.lang.reflect.InvocationHandler
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Proxy

/**
 * The player as the session, and so every controller, sees it. While spoken word plays, previous
 * and next step back and on by a few seconds within the item instead of leaving it: the system's
 * controls, a headset's buttons and the launcher's own screens all send previous and next, and in
 * a long book a "previous" that went back to its start would lose the owner's place. Music and
 * video are left as the player has them.
 *
 * Stepping on is possible on the last item too, so next stays offered there. The player itself
 * does not offer it on a one-item queue and says so to its listeners whenever its commands change;
 * the session passes what listeners hear straight to every controller, which then drops a next it
 * thinks is not offered. So listeners are told this player's own set instead, and told again when
 * the queue moves between spoken word and anything else, which changes the set with no word from
 * the player.
 */
@OptIn(UnstableApi::class)
class SpokenPlayer(player: Player) : ForwardingPlayer(player) {
    private val spoken get() = PlaybackRules.isSpoken(currentMediaItem?.mediaMetadata?.mediaType)

    // Each listener given, and the one that hears the player on its behalf. Listeners come and go
    // on the player's own thread.
    private val rewriting = HashMap<Player.Listener, Player.Listener>()

    override fun seekToPrevious() = if (spoken) seekBack() else super.seekToPrevious()

    override fun seekToNext() = if (spoken) seekForward() else super.seekToNext()

    override fun getAvailableCommands(): Player.Commands {
        val commands = super.getAvailableCommands()
        val addNext = PlaybackRules.offersSpokenNext(spoken, commands.contains(COMMAND_SEEK_FORWARD)) && !commands.contains(COMMAND_SEEK_TO_NEXT)
        return if (addNext) commands.buildUpon().add(COMMAND_SEEK_TO_NEXT).build() else commands
    }

    override fun isCommandAvailable(command: Int): Boolean = availableCommands.contains(command)

    override fun addListener(listener: Player.Listener) {
        if (listener in rewriting) return
        val own = rewritingFor(listener)
        rewriting[listener] = own
        super.addListener(own)
    }

    override fun removeListener(listener: Player.Listener) {
        rewriting.remove(listener)?.let { super.removeListener(it) }
    }

    /**
     * A listener that passes everything on to [inner] as it is, except which commands are
     * offered, which it reads from this player. Every other method of the listener is a Java
     * default, which Kotlin's own delegation does not pass on, so a proxy forwards them all,
     * including any a later Media3 adds. Methods are told apart by name, which holds while the
     * app is built without shrinking; turning a shrinker on needs Player.Listener kept by name.
     */
    private fun rewritingFor(inner: Player.Listener): Player.Listener {
        var told: Player.Commands = availableCommands
        fun tell() {
            val now = availableCommands
            if (now == told) return
            told = now
            inner.onAvailableCommandsChanged(now)
        }
        val handler = InvocationHandler { proxy, method, args ->
            when (method.name) {
                "equals" -> proxy === args?.get(0)
                "hashCode" -> System.identityHashCode(proxy)
                "toString" -> "SpokenPlayer listener"
                "onAvailableCommandsChanged" -> tell()
                else -> {
                    // What the listener throws is thrown as it would be without the proxy.
                    val result = try {
                        method.invoke(inner, *(args ?: emptyArray()))
                    } catch (e: InvocationTargetException) {
                        throw e.targetException
                    }
                    if (method.name == "onMediaItemTransition") tell()
                    result
                }
            }
        }
        return Proxy.newProxyInstance(Player.Listener::class.java.classLoader, arrayOf(Player.Listener::class.java), handler) as Player.Listener
    }

    companion object {
        /** How far previous steps back in spoken word: enough to hear again a sentence just missed. */
        const val BACK_MS = 15_000L

        /** How far next steps on: past a short aside or an advert without losing the thread. */
        const val FORWARD_MS = 30_000L
    }
}
