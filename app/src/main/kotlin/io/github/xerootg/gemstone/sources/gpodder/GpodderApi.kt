package io.github.xerootg.gemstone.sources.gpodder

import okhttp3.HttpUrl

/**
 * The calls one round of sync makes, whichever server answers them: a gpodder.net-style server
 * ([GpodderClient]) or a Nextcloud with its gpodder sync app ([NextcloudGpodderClient]). The
 * servers differ only in where the calls go and how they sign in; what is asked and what comes
 * back is the same, so [GpodderSync] keeps one set of rules for both. Every call fails only as a
 * [GpodderException].
 */
internal interface GpodderApi {
    /** The server, with the user name below, so a sync record is never carried to another account. */
    val base: HttpUrl
    val user: String

    /** The device id this phone's episode actions are sent under. */
    val device: String

    /** Whatever the server wants before the first round (signing in, naming this phone); nothing where it wants nothing. */
    suspend fun introduce(caption: String)

    /** Whatever the server wants when the account is signed out of here; nothing where it wants nothing. */
    suspend fun leave()

    suspend fun subscriptions(since: Long): SubscriptionChanges

    suspend fun sendSubscriptions(add: Collection<String>, remove: Collection<String>): UploadReply

    /** The episode actions since [since], at least the latest for each episode. */
    suspend fun actions(since: Long): ActionsReply

    suspend fun sendActions(actions: List<ActionOut>): UploadReply
}
