package io.github.xerootg.gemstone.automation.homeassistant

import io.github.xerootg.gemstone.automation.ActionException
import io.github.xerootg.gemstone.automation.ActionTime
import io.github.xerootg.gemstone.automation.Failure
import io.github.xerootg.gemstone.automation.Networks
import io.github.xerootg.gemstone.automation.fireLine
import io.github.xerootg.gemstone.sources.ServerAddress
import okhttp3.HttpUrl
import okhttp3.OkHttpClient

/** How a sign-in ended: with the addresses and a name to show, or with one line saying why not. */
internal sealed interface HaSignInResult {
    class Done(val addresses: HaAddresses, val label: String) : HaSignInResult

    class Refused(val line: String) : HaSignInResult
}

/**
 * Signing in to a Home Assistant server with a long-lived access token: the API's own status
 * call proves both the address and the token before anything is saved. With a home network
 * address as well, both are asked at once, as every later call does, so a server can be signed
 * in to while the home's internet is down; whichever answers as Home Assistant proves the token.
 */
internal object HaSignIn {
    const val WRONG_TOKEN = "the server turned the token down: check it, or make a new one"
    const val NOT_HA = "the server answered, but not as home assistant"
    const val BAD_TOKEN = "that token has characters a token cannot have: paste it again"
    const val BAD_HOME = "the home network address is not a web address"

    suspend fun signIn(
        read: OkHttpClient,
        send: OkHttpClient,
        address: String,
        token: String,
        home: String = "",
        homeWifi: List<String> = emptyList(),
        networks: Networks = Networks.Unknown,
        time: ActionTime = ActionTime.System,
    ): HaSignInResult {
        val base = addressOf(address) ?: return HaSignInResult.Refused(ServerAddress.BAD_ADDRESS)
        val homeBase = if (home.isBlank()) null else addressOf(home) ?: return HaSignInResult.Refused(BAD_HOME)
        // A header cannot carry these; checked here so the token never reaches an error.
        if (token.trim().let { it.isEmpty() || it.any { c -> c < '!' || c > '~' } }) return HaSignInResult.Refused(BAD_TOKEN)
        val addresses = HaAddresses(base, homeBase, homeWifi)
        val client = HaClient(read, send, HaRouter(addresses, networks, time), token.trim())
        return try {
            val name = client.check()
            HaSignInResult.Done(addresses, name?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: base.host)
        } catch (e: ActionException) {
            val line = when {
                ServerAddress.guessedHttps(address) && e.failure == Failure.Unreachable -> ServerAddress.NO_HTTPS
                e.status == 401 || e.status == 403 -> WRONG_TOKEN
                e.failure == Failure.Gone || e.failure == Failure.Unexpected -> NOT_HA
                else -> fireLine(e.failure, e.status)
            }
            // Which address said no matters when the two lead to different servers.
            val atHome = client.route.lastWay.value?.way == Way.HOME
            HaSignInResult.Refused(if (atHome) "the home network address: $line" else line)
        }
    }

    /** A server's address as typed, made whole, without the path of its pages or API copied along. */
    fun addressOf(typed: String): HttpUrl? = ServerAddress.of(typed) { emptyList() }
}
