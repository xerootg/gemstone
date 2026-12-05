package io.github.xerootg.zunelauncher.sources.subsonic

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * How this app signs every request to one server. Kept only encrypted (see AccountStore) and
 * only in memory otherwise; none of these print their contents.
 */
@Serializable
internal sealed interface SubsonicAuth {
    /** The query parameters that sign a request. */
    fun params(): List<Pair<String, String>>

    /** The user this signs in as, when the sign-in names one; an API key does not. */
    val user: String? get() = null

    /**
     * The password exchanged for a salted token at sign-in, and then forgotten. The server
     * checks the token against the password it holds, so one salt and token serve for good.
     */
    @Serializable
    @SerialName("token")
    class Token(override val user: String, val salt: String, val token: String) : SubsonicAuth {
        override fun params() = listOf("u" to user, "t" to token, "s" to salt)
        override fun toString() = "Token"
    }

    /**
     * For servers that refuse tokens (users signed in through a directory, say): the password
     * itself has to travel with each request, hex-encoded as the API asks.
     */
    @Serializable
    @SerialName("password")
    class Password(override val user: String, val password: String) : SubsonicAuth {
        override fun params() = listOf("u" to user, "p" to "enc:" + hex(password.toByteArray()))
        override fun toString() = "Password"
    }

    /** An API key the owner made on the server, for servers that offer them. No user name goes with it. */
    @Serializable
    @SerialName("key")
    class ApiKey(val key: String) : SubsonicAuth {
        override fun params() = listOf("apiKey" to key)
        override fun toString() = "ApiKey"
    }

    companion object {
        fun token(user: String, password: String, random: SecureRandom = SecureRandom()): Token {
            val salt = hex(ByteArray(8).also(random::nextBytes))
            return Token(user, salt, tokenFor(password, salt))
        }

        /** The API's token: md5 of the password followed by the salt, in lowercase hex. */
        fun tokenFor(password: String, salt: String): String =
            hex(MessageDigest.getInstance("MD5").digest((password + salt).toByteArray()))

        fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }
    }
}
