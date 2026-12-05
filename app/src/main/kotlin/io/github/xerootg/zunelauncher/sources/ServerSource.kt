package io.github.xerootg.zunelauncher.sources

import io.github.xerootg.zunelauncher.media.MediaSource

/** A source on a server, reached through one saved account. */
interface ServerSource : MediaSource {
    /**
     * Asks the server again if it was in trouble or has not been asked for a while; called
     * when the app comes back, which is when the owner may have fixed it or added music.
     */
    fun refresh()

    /** Asks the server again at once if it is in trouble, and lets failed reads go out again: the owner asked to try again. */
    fun retry()

    /**
     * Tells the server this phone is signing out, where its sign-in is a token the server can
     * revoke. Best effort: the account is forgotten on the phone whether or not this reaches it.
     */
    suspend fun signOut() {}
    /** Lets go of whatever the source runs in the background; called once it is no longer listed. */
    fun close() {}
}
