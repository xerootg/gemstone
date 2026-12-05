package io.github.xerootg.zunelauncher.sources.subsonic

import io.github.xerootg.zunelauncher.media.SourceTrouble
import io.github.xerootg.zunelauncher.sources.ServerAddress
import io.github.xerootg.zunelauncher.sources.troubleLine
import okhttp3.HttpUrl
import okhttp3.OkHttpClient

/** How a sign-in ended: with what to keep for the account, or with one line saying why not. */
internal sealed interface SignIn {
    class Done(val address: HttpUrl, val auth: SubsonicAuth, val label: String) : SignIn
    class Refused(val line: String) : SignIn
}

/**
 * Signing in to a Subsonic server. A password is turned into a salted token straight away and
 * only the token is kept; the server is asked once with it to prove it works. When the server
 * refuses tokens, the password itself is kept, as the API leaves no other way. An API key is
 * used only when the server says it offers them.
 */
internal object SubsonicSignIn {
    const val NO_KEYS = "this server does not offer api keys: sign in with a password"

    suspend fun signIn(http: OkHttpClient, address: String, user: String, secret: String, useKey: Boolean): SignIn {
        val base = addressOf(address) ?: return SignIn.Refused(ServerAddress.BAD_ADDRESS)
        return try {
            if (useKey) withKey(http, base, secret) else withPassword(http, base, user, secret)
        } catch (e: SubsonicException) {
            // An address typed without a scheme was tried as https; a home server often has none.
            val guessed = ServerAddress.guessedHttps(address)
            SignIn.Refused(if (guessed && e.trouble == SourceTrouble.Unreachable) ServerAddress.NO_HTTPS else troubleLine(e.trouble))
        }
    }

    private suspend fun withPassword(http: OkHttpClient, base: HttpUrl, user: String, password: String): SignIn {
        val token = SubsonicAuth.token(user, password)
        return try {
            done(http, base, token)
        } catch (e: SubsonicException) {
            // 41 and 42: this server or this user cannot use tokens; the API says to try another way.
            if (e.code != 41 && e.code != 42) throw e
            done(http, base, SubsonicAuth.Password(user, password))
        }
    }

    private suspend fun withKey(http: OkHttpClient, base: HttpUrl, key: String): SignIn {
        // The extension list is the one call the API requires to work without signing in. A
        // server from before these extensions answers it with an error, which means no keys.
        val offered = try {
            SubsonicClient(http, base, null).get("getOpenSubsonicExtensions", signed = false)
                .openSubsonicExtensions.orEmpty().any { it.name == "apiKeyAuthentication" }
        } catch (e: SubsonicException) {
            if (e.trouble != SourceTrouble.Failed) throw e
            false
        }
        if (!offered) return SignIn.Refused(NO_KEYS)
        return done(http, base, SubsonicAuth.ApiKey(key))
    }

    private suspend fun done(http: OkHttpClient, base: HttpUrl, auth: SubsonicAuth): SignIn {
        val reply = SubsonicClient(http, base, auth).get("ping")
        return SignIn.Done(base, auth, labelOf(reply.type, base))
    }

    /** What the owner sees the server called: its own name for itself, or else its host. */
    fun labelOf(type: String?, base: HttpUrl): String = type?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: base.host

    /** The server's address as typed, made whole (see [ServerAddress.of]), without the API's own "/rest". */
    fun addressOf(typed: String): HttpUrl? = ServerAddress.of(typed) { if (it.lastOrNull() == "rest") it.dropLast(1) else it }
}
