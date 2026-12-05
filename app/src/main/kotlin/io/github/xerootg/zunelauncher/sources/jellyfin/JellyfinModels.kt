package io.github.xerootg.zunelauncher.sources.jellyfin

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// The parts of Jellyfin's JSON answers this app reads; anything else is ignored. Field names
// are the API's own, which capitalises them.

@Serializable
internal class PublicInfo(
    @SerialName("ServerName") val serverName: String? = null,
    @SerialName("Id") val id: String? = null,
    @SerialName("Version") val version: String? = null,
    @SerialName("ProductName") val productName: String? = null,
)

@Serializable
internal class AuthResult(
    @SerialName("AccessToken") val accessToken: String? = null,
    @SerialName("User") val user: UserInfo? = null,
) {
    // Holds a token; keep it out of anything that prints this object.
    override fun toString() = "AuthResult"
}

@Serializable
internal class UserInfo(@SerialName("Id") val id: String = "")

@Serializable
internal class ItemList(@SerialName("Items") val items: List<Item> = emptyList())

@Serializable
internal class Item(
    @SerialName("Id") val id: String,
    @SerialName("Name") val name: String? = null,
    /** The name the server orders lists by: by default without a leading "the", "a" or "an". */
    @SerialName("SortName") val sortName: String? = null,
    @SerialName("Type") val type: String? = null,
    @SerialName("ProductionYear") val productionYear: Int? = null,
    /** Ten-millionths of a second, as the API counts time. */
    @SerialName("RunTimeTicks") val runTimeTicks: Long? = null,
    @SerialName("IndexNumber") val indexNumber: Int? = null,
    @SerialName("ChildCount") val childCount: Int? = null,
    @SerialName("Overview") val overview: String? = null,
    @SerialName("SeriesName") val seriesName: String? = null,
    @SerialName("SeriesId") val seriesId: String? = null,
    @SerialName("SeriesPrimaryImageTag") val seriesPrimaryImageTag: String? = null,
    @SerialName("ImageTags") val imageTags: Map<String, String> = emptyMap(),
    @SerialName("UserData") val userData: UserData? = null,
)

@Serializable
internal class UserData(
    @SerialName("PlaybackPositionTicks") val playbackPositionTicks: Long = 0,
    @SerialName("Played") val played: Boolean = false,
)

@Serializable
internal class PlaybackInfo(
    @SerialName("MediaSources") val mediaSources: List<MediaSourceInfo> = emptyList(),
    @SerialName("PlaySessionId") val playSessionId: String? = null,
    @SerialName("ErrorCode") val errorCode: String? = null,
)

@Serializable
internal class MediaSourceInfo(
    @SerialName("Id") val id: String? = null,
    @SerialName("SupportsDirectPlay") val supportsDirectPlay: Boolean = false,
    @SerialName("SupportsTranscoding") val supportsTranscoding: Boolean = false,
    @SerialName("TranscodingUrl") val transcodingUrl: String? = null,
    @SerialName("TranscodingSubProtocol") val transcodingSubProtocol: String? = null,
) {
    // A transcoding address carries the sign-in.
    override fun toString() = "MediaSourceInfo"
}
