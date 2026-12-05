package io.github.xerootg.zunelauncher.sources.gpodder

import io.github.xerootg.zunelauncher.media.SourceTrouble
import io.github.xerootg.zunelauncher.sources.ServerAddress
import io.github.xerootg.zunelauncher.sources.troubleLine
import okhttp3.HttpUrl
import okhttp3.OkHttpClient

/** How a sign-in ended: with what to keep for the account, or with one line saying why not. */
internal sealed interface GpodderSignInResult {
    class Done(val address: HttpUrl, val auth: GpodderAuth, val label: String) : GpodderSignInResult
    class Refused(val line: String) : GpodderSignInResult
}

/**
 * Signing in to a gpodder-compatible sync server: the user name and password are proved by
 * logging in, and the phone is named to the server as a device of its own. A server that has no
 * login call (an older one) is proved by naming the device instead, which also needs the password.
 */
internal object GpodderSignIn {
    const val NOT_GPODDER = "the server answered, but not as a gpodder sync server"

    suspend fun signIn(http: OkHttpClient, address: String, user: String, password: String, deviceName: String): GpodderSignInResult {
        val base = addressOf(address) ?: return GpodderSignInResult.Refused(ServerAddress.BAD_ADDRESS)
        val auth = GpodderAuth(password, deviceId(deviceName))
        val client = GpodderClient(http, base, user, password, auth.device)
        return try {
            val loggedIn = try {
                client.login()
                true
            } catch (e: GpodderException) {
                if (e.status != 404) throw e
                false
            }
            try {
                client.nameDevice(deviceName.trim().ifEmpty { auth.device })
            } catch (e: GpodderException) {
                // Logged in, the device is only a courtesy; not logged in, it was the proof.
                if (!loggedIn || e.trouble != SourceTrouble.Failed) throw e
            }
            GpodderSignInResult.Done(base, auth, base.host)
        } catch (e: GpodderException) {
            val line = when {
                ServerAddress.guessedHttps(address) && e.trouble == SourceTrouble.Unreachable -> ServerAddress.NO_HTTPS
                e.status == 404 -> NOT_GPODDER
                else -> troubleLine(e.trouble)
            }
            GpodderSignInResult.Refused(line)
        }
    }

    /**
     * The device id for a name the owner typed: lower case letters, digits and hyphens, which
     * every server takes; the app's own name when nothing usable was typed.
     */
    fun deviceId(name: String): String =
        name.lowercase().replace(NOT_IN_ID, "-").trim('-').take(64).ifEmpty { "zune-launcher" }

    /** The server's address as typed, made whole (see [ServerAddress.of]), without the API's own path copied along. */
    fun addressOf(typed: String): HttpUrl? = ServerAddress.of(typed) { segments ->
        val api = segments.indexOf("api")
        if (api >= 0) segments.take(api) else segments
    }

    private val NOT_IN_ID = Regex("[^a-z0-9]+")
}
