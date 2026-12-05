package io.github.xerootg.zunelauncher.sources.jellyfin

import io.github.xerootg.zunelauncher.media.SourceTrouble
import io.github.xerootg.zunelauncher.sources.ServerAddress
import io.github.xerootg.zunelauncher.sources.troubleLine
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.OkHttpClient

/** How a sign-in ended: with what to keep for the account, or with one line saying why not. */
internal sealed interface JellyfinSignInResult {
    class Done(val address: HttpUrl, val auth: JellyfinAuth, val label: String) : JellyfinSignInResult
    class Refused(val line: String) : JellyfinSignInResult
}

/**
 * Signing in to a Jellyfin server. The server's public information is read first, which proves
 * the address is a Jellyfin server before any password is sent to it; then the user name and
 * password are exchanged for an access token, and only the token is kept.
 */
internal object JellyfinSignIn {
    const val NOT_JELLYFIN = "the server answered, but not as a jellyfin server"

    /** The product name a Jellyfin server gives in its public information. */
    const val PRODUCT = "Jellyfin Server"

    suspend fun signIn(
        http: OkHttpClient,
        info: JellyfinClientInfo,
        deviceId: String,
        address: String,
        user: String,
        password: String,
    ): JellyfinSignInResult {
        val base = addressOf(address) ?: return JellyfinSignInResult.Refused(ServerAddress.BAD_ADDRESS)
        val client = JellyfinClient(http, base, info, deviceId, null)
        return try {
            val server = client.get("System/Info/Public", emptyList(), PublicInfo.serializer())
            // An id alone could come from anything, a server of a related make included; the
            // product name is what Jellyfin calls itself.
            if (server.id.isNullOrBlank() || !server.productName.equals(PRODUCT, ignoreCase = true)) {
                return JellyfinSignInResult.Refused(NOT_JELLYFIN)
            }
            val body = buildJsonObject {
                put("Username", user)
                put("Pw", password)
            }
            val result = client.post("Users/AuthenticateByName", emptyList(), body, AuthResult.serializer())
            val token = result?.accessToken?.takeIf { it.isNotBlank() }
            val userId = result?.user?.id?.takeIf { it.isNotBlank() }
            if (token == null || userId == null) return JellyfinSignInResult.Refused(NOT_JELLYFIN)
            JellyfinSignInResult.Done(base, JellyfinAuth(userId, token, deviceId), labelOf(server.serverName, base))
        } catch (e: JellyfinException) {
            // An address typed without a scheme was tried as https; a home server often has none.
            val guessed = ServerAddress.guessedHttps(address)
            // A missing public page means this is not a Jellyfin server at all.
            val line = when {
                guessed && e.trouble == SourceTrouble.Unreachable -> ServerAddress.NO_HTTPS
                !e.aboutServer -> NOT_JELLYFIN
                else -> troubleLine(e.trouble)
            }
            JellyfinSignInResult.Refused(line)
        }
    }

    /** What the owner sees the server called: the name it was given, or else its host. */
    fun labelOf(serverName: String?, base: HttpUrl): String = serverName?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: base.host

    /**
     * The server's address as typed, made whole (see [ServerAddress.of]), without the path of its
     * web pages, which an owner may have copied from the browser: everything from "/web" on.
     */
    fun addressOf(typed: String): HttpUrl? = ServerAddress.of(typed) { segments ->
        val web = segments.indexOfFirst { it.equals("web", ignoreCase = true) }
        if (web >= 0) segments.take(web) else segments
    }
}
