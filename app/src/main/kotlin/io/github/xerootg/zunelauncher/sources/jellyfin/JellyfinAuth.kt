package io.github.xerootg.zunelauncher.sources.jellyfin

import kotlinx.serialization.Serializable
import java.net.URLEncoder

/**
 * What this app keeps for one Jellyfin account, sealed (see AccountStore): the access token the
 * password was exchanged for, whose user it is, and the device id the token was issued to. The
 * password itself is never kept. Prints nothing of itself.
 */
@Serializable
internal class JellyfinAuth(val userId: String, val token: String, val deviceId: String) {
    override fun toString() = "JellyfinAuth"
}

/**
 * How this app names itself to the server, honestly: its own name and version, and the phone it
 * runs on, as Jellyfin's dashboard lists them beside the session.
 */
class JellyfinClientInfo(val version: String, val device: String) {
    /**
     * The value of the Authorization header Jellyfin reads who is asking from, with [token] once
     * signed in. Values are percent-encoded, as the server decodes them.
     */
    internal fun header(deviceId: String, token: String?): String {
        val parts = listOfNotNull(
            "Client" to CLIENT,
            "Device" to device,
            "DeviceId" to deviceId,
            "Version" to version,
            token?.let { "Token" to it },
        )
        return "MediaBrowser " + parts.joinToString(", ") { (key, value) -> "$key=\"${URLEncoder.encode(value, "UTF-8")}\"" }
    }

    companion object {
        const val CLIENT = "zune-launcher"
    }
}
