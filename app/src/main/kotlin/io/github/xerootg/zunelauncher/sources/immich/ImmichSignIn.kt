package io.github.xerootg.zunelauncher.sources.immich

import io.github.xerootg.zunelauncher.media.SourceTrouble
import io.github.xerootg.zunelauncher.sources.ServerAddress
import io.github.xerootg.zunelauncher.sources.troubleLine
import okhttp3.HttpUrl
import okhttp3.OkHttpClient

/** How a sign-in ended: with the address and who the key belongs to, or with one line saying why not. */
internal sealed interface ImmichSignInResult {
    class Done(val address: HttpUrl, val user: String) : ImmichSignInResult

    class Refused(val line: String) : ImmichSignInResult
}

/**
 * Signing in to an Immich server with an API key the owner made there. The server's ping, which
 * needs no key, proves the address is an Immich server before the key is sent to it; asking who
 * the key belongs to then proves the key.
 */
internal object ImmichSignIn {
    const val NOT_IMMICH = "the server answered, but not as an immich server"
    const val WRONG_KEY = "the server turned the api key down: check it, or make a new one with every permission"
    const val BAD_KEY = "that key has characters a key cannot have: paste it again"

    suspend fun signIn(http: OkHttpClient, address: String, key: String): ImmichSignInResult {
        val base = addressOf(address) ?: return ImmichSignInResult.Refused(ServerAddress.BAD_ADDRESS)
        val trimmed = key.trim()
        // A header cannot carry these; checked here so the key never reaches an error.
        if (trimmed.isEmpty() || trimmed.any { it < '!' || it > '~' }) return ImmichSignInResult.Refused(BAD_KEY)
        val client = ImmichClient(http, base, trimmed)
        return try {
            val ping = client.get("server/ping", emptyList(), Ping.serializer(), withKey = false)
            if (ping.res != "pong") return ImmichSignInResult.Refused(NOT_IMMICH)
            val user = client.get("users/me", emptyList(), ImmichUser.serializer())
            ImmichSignInResult.Done(base, user.name.ifBlank { user.email }.trim())
        } catch (e: ImmichException) {
            val line = when {
                // An address typed without a scheme was tried as https; a home server often has none.
                ServerAddress.guessedHttps(address) && e.trouble == SourceTrouble.Unreachable -> ServerAddress.NO_HTTPS
                e.trouble == SourceTrouble.WrongSignIn -> WRONG_KEY
                !e.aboutServer -> NOT_IMMICH
                else -> troubleLine(e.trouble)
            }
            ImmichSignInResult.Refused(line)
        }
    }

    /**
     * The server's address as typed, made whole (see [ServerAddress.of]), without the path of the
     * web pages or the API that an owner may have copied along: everything from "/api", "/photos"
     * or "/albums" on.
     */
    fun addressOf(typed: String): HttpUrl? = ServerAddress.of(typed) { segments ->
        val page = segments.indexOfFirst { it.lowercase() in PAGE_PATHS }
        if (page >= 0) segments.take(page) else segments
    }

    private val PAGE_PATHS = setOf("api", "photos", "albums", "auth", "user-settings")
}
