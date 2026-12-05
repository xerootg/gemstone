package io.github.xerootg.zunelauncher.sources.audiobookshelf

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.util.Base64

/**
 * What this app keeps for one Audiobookshelf account, sealed (see AccountStore). [access] is
 * what every call carries: a short-lived token that [refresh] renews, the old kind of token
 * that never expires, or an API key made on the server; the last two have no [refresh].
 * [deviceId] names this phone to the server's list of listening sessions. The password itself
 * is never kept. Prints nothing of itself.
 */
@Serializable
internal data class AbsAuth(val access: String, val refresh: String?, val deviceId: String) {
    override fun toString() = "AbsAuth"
}

/** Reading the expiry out of a token, so it can be renewed before it runs out rather than after a refusal. */
internal object AbsTokens {
    /** How long before its expiry a token is renewed. */
    const val RENEW_BEFORE_MS = 2 * 60 * 1000L

    /**
     * When [token] expires, in milliseconds since 1970, or null when it never does or is not a
     * token this app can read (an old token or an API key with no expiry, say). Only the
     * middle part is read; nothing is verified, since only the server's word counts.
     */
    fun expiresAt(token: String): Long? = try {
        val payload = token.split('.').getOrNull(1) ?: return null
        val text = String(Base64.getUrlDecoder().decode(payload.trimEnd('=')))
        Json.parseToJsonElement(text).jsonObject["exp"]?.jsonPrimitive?.longOrNull?.times(1000)
    } catch (e: Exception) {
        null
    }

    /** Whether [token] has run out, or will within [RENEW_BEFORE_MS] of [now]. */
    fun expiresSoon(token: String, now: Long): Boolean = expiresAt(token)?.let { it - now < RENEW_BEFORE_MS } ?: false
}
