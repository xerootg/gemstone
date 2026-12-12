package io.github.xerootg.gemstone.sources.gpodder

import io.github.xerootg.gemstone.media.SourceTrouble
import io.github.xerootg.gemstone.nextcloud.NextcloudCalls
import io.github.xerootg.gemstone.nextcloud.NextcloudLogin
import io.github.xerootg.gemstone.sources.fetch
import io.github.xerootg.gemstone.sources.troubleOf
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.putJsonArray
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

/**
 * The same sync calls, made to a Nextcloud with its gpodder sync app, signed with the app
 * password the Nextcloud account holds. The app keeps one list per user, with no devices and no
 * sign-in of its own, so there is nothing to introduce or leave.
 *
 * The app password is asked of [login] for each call and never held: the owner may sign in again
 * meanwhile, and a sign-in for another server or user is never used for this one. Reads may be
 * retried and follow a redirect only on the same server ([NextcloudCalls.read]); uploads reach
 * the network at most once per call and follow no redirect ([NextcloudCalls.send]), and one that
 * fails stays waiting in the feeds' record for the next round. Both are held to the Nextcloud
 * calls' time limits.
 */
internal class NextcloudGpodderClient(
    private val calls: NextcloudCalls,
    override val base: HttpUrl,
    override val user: String,
    override val device: String,
    private val login: () -> NextcloudLogin?,
) : GpodderApi {
    override suspend fun introduce(caption: String) = Unit

    override suspend fun leave() = Unit

    override suspend fun subscriptions(since: Long): SubscriptionChanges =
        send(calls.read, get(listOf("subscriptions"), "since" to "$since"), SubscriptionChanges.serializer())

    override suspend fun sendSubscriptions(add: Collection<String>, remove: Collection<String>): UploadReply {
        val body = buildJsonObject {
            putJsonArray("add") { add.forEach { add(JsonPrimitive(it)) } }
            putJsonArray("remove") { remove.forEach { add(JsonPrimitive(it)) } }
        }
        return send(calls.send, post(listOf("subscription_change", "create"), body.toString()), UploadReply.serializer())
    }

    /**
     * The actions the app has for each episode since a little before [since]. The app picks
     * actions by the time each was made rather than when it arrived, so a play made on a phone
     * that was offline and sent later would fall before the last round's timestamp and never be
     * heard; asking from [LOOKBACK_S] earlier hears it. Hearing an action again changes nothing,
     * as only a newer one is taken. "new" comes only when every kind of action is asked for.
     */
    override suspend fun actions(since: Long): ActionsReply {
        val from = if (since <= 0) 0 else (since - LOOKBACK_S).coerceAtLeast(0)
        return send(calls.read, get(listOf("episode_action"), "since" to "$from", "allActions" to "true"), ActionsReply.serializer())
    }

    override suspend fun sendActions(actions: List<ActionOut>): UploadReply {
        val body = GpodderClient.json.encodeToString(ListSerializer(ActionOut.serializer()), actions)
        return send(calls.send, post(listOf("episode_action", "create"), body), UploadReply.serializer())
    }

    private fun url(segments: List<String>, vararg params: Pair<String, String>): HttpUrl {
        val builder = base.newBuilder().addPathSegment("index.php").addPathSegment("apps").addPathSegment("gpoddersync")
        segments.forEach(builder::addPathSegment)
        params.forEach { (k, v) -> builder.addQueryParameter(k, v) }
        return builder.build()
    }

    private fun get(segments: List<String>, vararg params: Pair<String, String>) = Request.Builder().url(url(segments, *params)).get()

    private fun post(segments: List<String>, body: String) = Request.Builder().url(url(segments)).post(body.toRequestBody(JSON))

    private suspend fun <T> send(http: OkHttpClient, builder: Request.Builder, reader: KSerializer<T>): T {
        // The sign-in kept now, only while it is still this account's.
        val now = login()?.takeIf { it.server == base && it.loginName == user } ?: throw GpodderException(SourceTrouble.SignedOut)
        val request = builder
            .header("Authorization", Credentials.basic(now.loginName, now.appPassword, Charsets.UTF_8))
            .header("Accept", "application/json")
            .build()
        return try {
            http.fetch(request) { reply -> GpodderClient.json.decodeFromString(reader, read(reply)) }
        } catch (e: GpodderException) {
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw GpodderException(troubleOf(e))
        }
    }

    // A refusal says the app password is no longer good, and 404 that the app is not installed
    // (or was removed since), which every round says too; anything else not a success (a redirect
    // is never followed) is a failure, with its status for the caller.
    private fun read(reply: Response): String {
        when {
            reply.code == 401 || reply.code == 403 -> throw GpodderException(SourceTrouble.WrongSignIn, reply.code)
            reply.code == 404 -> throw GpodderException(SourceTrouble.Missing, reply.code)
            !reply.isSuccessful -> throw GpodderException(SourceTrouble.Failed, reply.code)
        }
        val body = reply.body ?: throw GpodderException(SourceTrouble.Failed, reply.code)
        // A first round brings the whole history; still never more than the phone can hold.
        if (body.contentLength() > GpodderClient.MOST_BYTES || body.source().request(GpodderClient.MOST_BYTES + 1)) {
            throw GpodderException(SourceTrouble.Failed, reply.code)
        }
        return body.source().readUtf8()
    }

    companion object {
        private val JSON = "application/json".toMediaType()

        /** How far before the last round's timestamp actions are asked for again: a week. */
        const val LOOKBACK_S = 7 * 24 * 60 * 60L
    }
}
