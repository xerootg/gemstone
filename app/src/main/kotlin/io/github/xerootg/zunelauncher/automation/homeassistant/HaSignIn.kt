package io.github.xerootg.zunelauncher.automation.homeassistant

import io.github.xerootg.zunelauncher.automation.ActionException
import io.github.xerootg.zunelauncher.automation.Failure
import io.github.xerootg.zunelauncher.automation.fireLine
import io.github.xerootg.zunelauncher.sources.ServerAddress
import okhttp3.HttpUrl
import okhttp3.OkHttpClient

/** How a sign-in ended: with the address and a name to show, or with one line saying why not. */
internal sealed interface HaSignInResult {
    class Done(val address: HttpUrl, val label: String) : HaSignInResult

    class Refused(val line: String) : HaSignInResult
}

/**
 * Signing in to a Home Assistant server with a long-lived access token: the API's own status
 * call proves both the address and the token before anything is saved.
 */
internal object HaSignIn {
    const val WRONG_TOKEN = "the server turned the token down: check it, or make a new one"
    const val NOT_HA = "the server answered, but not as home assistant"
    const val BAD_TOKEN = "that token has characters a token cannot have: paste it again"

    suspend fun signIn(read: OkHttpClient, send: OkHttpClient, address: String, token: String): HaSignInResult {
        val base = addressOf(address) ?: return HaSignInResult.Refused(ServerAddress.BAD_ADDRESS)
        // A header cannot carry these; checked here so the token never reaches an error.
        if (token.trim().let { it.isEmpty() || it.any { c -> c < '!' || c > '~' } }) return HaSignInResult.Refused(BAD_TOKEN)
        return try {
            val name = HaClient(read, send, base, token.trim()).check()
            HaSignInResult.Done(base, name?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: base.host)
        } catch (e: ActionException) {
            val line = when {
                ServerAddress.guessedHttps(address) && e.failure == Failure.Unreachable -> ServerAddress.NO_HTTPS
                e.status == 401 || e.status == 403 -> WRONG_TOKEN
                e.failure == Failure.Gone || e.failure == Failure.Unexpected -> NOT_HA
                else -> fireLine(e.failure, e.status)
            }
            HaSignInResult.Refused(line)
        }
    }

    /** The server's address as typed, made whole, without the path of its pages or API copied along. */
    fun addressOf(typed: String): HttpUrl? = ServerAddress.of(typed) { emptyList() }
}
