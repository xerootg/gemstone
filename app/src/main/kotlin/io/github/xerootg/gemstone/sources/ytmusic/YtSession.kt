/*
 * Signing a call with a session's SAPISID cookie follows InnerTune
 * (https://github.com/z-huang/InnerTune), Copyright (C) Zion Huang and contributors, under the
 * GNU GPL v3. See third_party/innertune/NOTICE.
 */
package io.github.xerootg.gemstone.sources.ytmusic

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.security.MessageDigest

/**
 * The owner's session with the service: the cookies a signed call carries, and the name of the
 * account they belong to. It is a key to the owner's Google account, so it is only ever held in
 * memory or sealed (see [YtMusicAccount]), and it prints as nothing but its type.
 */
@Serializable
internal class YtSession(val cookies: Map<String, String>, val name: String) {
    /** The Cookie header of a signed call. */
    val cookieHeader: String get() = cookies.entries.joinToString("; ") { (name, value) -> "$name=$value" }

    /** The Authorization header of a call signed at [epochSeconds] for [origin]. */
    fun authorization(epochSeconds: Long, origin: String = YtMusicInterface.ORIGIN): String {
        val hash = sha1Hex("$epochSeconds ${cookies[YtMusicInterface.SIGNING_COOKIE].orEmpty()} $origin")
        return "${YtMusicInterface.AUTH_SCHEME} ${epochSeconds}_$hash"
    }

    fun named(name: String) = YtSession(cookies, name)

    override fun toString() = "YtSession"

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun encode(session: YtSession): String = json.encodeToString(serializer(), session)

        /** Null for anything that is not a session as [encode] writes one. */
        fun decode(text: String): YtSession? = try {
            json.decodeFromString(serializer(), text).takeIf { it.cookies[YtMusicInterface.SIGNING_COOKIE].isNullOrEmpty().not() }
        } catch (e: Exception) {
            null
        }

        /**
         * The cookies of a browser's Cookie header ("a=1; b=2") that a signed call needs, and only
         * those. A cookie without a value, or written twice, is left as the first one. A value with
         * anything but visible ASCII cannot go in a request header, so it is not taken either.
         */
        fun cookiesOf(header: String?): Map<String, String> {
            val found = LinkedHashMap<String, String>()
            for (part in header.orEmpty().split(';')) {
                val name = part.substringBefore('=').trim()
                val value = part.substringAfter('=', "").trim()
                if (name in YtMusicInterface.SESSION_COOKIES && value.isNotEmpty() && value.all { it in '!'..'~' } && name !in found) found[name] = value
            }
            return found
        }

        /** Whether [header] shows a finished Google sign-in at all, signing cookie or not. */
        fun showsSignIn(header: String?): Boolean =
            header.orEmpty().split(';').any { it.substringBefore('=').trim() in YtMusicInterface.SIGNED_IN_HINTS }

        private fun sha1Hex(text: String): String =
            MessageDigest.getInstance("SHA-1").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
