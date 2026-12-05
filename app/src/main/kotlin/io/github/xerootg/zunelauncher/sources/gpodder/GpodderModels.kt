package io.github.xerootg.zunelauncher.sources.gpodder

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * What this app keeps for one sync account, sealed (see AccountStore): the password, since the
 * API signs every call with it and offers no lasting token in its place (its login gives only
 * a session cookie that runs out), and the device id this phone syncs as. Prints nothing of itself.
 */
@Serializable
internal data class GpodderAuth(val password: String, val device: String) {
    override fun toString() = "GpodderAuth"
}

/** The subscriptions added and removed on the server since a timestamp, and the server's timestamp now. */
@Serializable
internal class SubscriptionChanges(val add: List<String> = emptyList(), val remove: List<String> = emptyList(), val timestamp: Long = 0)

/**
 * What the server answers to an upload: the addresses it cleaned up, each as the old one and the
 * new one (the new one empty when it would not take it). Its timestamp is not used; see
 * [io.github.xerootg.zunelauncher.sources.feeds.FeedStore.subscriptionsSent].
 */
@Serializable
internal class UploadReply(@SerialName("update_urls") val updateUrls: List<List<String>> = emptyList()) {
    fun rewrites(): Map<String, String> = updateUrls.filter { it.size == 2 }.associate { it[0] to it[1] }
}

/** One episode action as sent: a play, from [started] to [position] of [total], in whole seconds. */
@Serializable
internal class ActionOut(
    val podcast: String,
    val episode: String,
    val device: String,
    val action: String,
    val timestamp: String,
    val guid: String? = null,
    val started: Long? = null,
    val position: Long? = null,
    val total: Long? = null,
)

/** One episode action as received. Some servers send seconds with a fraction, so they are read as such. */
@Serializable
internal class ActionIn(
    val podcast: String = "",
    val episode: String = "",
    val action: String = "",
    val timestamp: String? = null,
    val position: Double? = null,
    val total: Double? = null,
)

@Serializable
internal class ActionsReply(val actions: List<ActionIn> = emptyList(), val timestamp: Long = 0)
