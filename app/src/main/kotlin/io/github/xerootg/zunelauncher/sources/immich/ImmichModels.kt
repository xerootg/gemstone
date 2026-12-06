package io.github.xerootg.zunelauncher.sources.immich

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

// Only the fields read here; every answer has many more, which are left unread.

/** `GET /api/server/ping`, which answers without a key. */
@Serializable
internal class Ping(val res: String = "")

/** `GET /api/users/me`: who the key belongs to. */
@Serializable
internal class ImmichUser(val name: String = "", val email: String = "")

/** One album of `GET /api/albums`. */
@Serializable
internal class ImmichAlbum(
    val id: String,
    val albumName: String = "",
    val albumThumbnailAssetId: String? = null,
    val assetCount: Int = 0,
)

/** One month of `GET /api/timeline/buckets`: when it starts, as the server names it, and how much is in it. */
@Serializable
internal class ImmichBucket(val timeBucket: String, val count: Int = 0)

/**
 * `GET /api/timeline/bucket`: one month's assets, one array per field, the same place in each
 * array being the same asset. A duration is milliseconds on newer servers and "h:mm:ss.fff" on
 * older ones, so it is read either way.
 */
@Serializable
internal class ImmichBucketAssets(
    val id: List<String> = emptyList(),
    val isImage: List<Boolean> = emptyList(),
    val ratio: List<Double?> = emptyList(),
    val duration: List<JsonElement?> = emptyList(),
)

/** `GET /api/assets/<id>`: what sharing needs to name the file. */
@Serializable
internal class ImmichAsset(
    val id: String,
    val originalFileName: String = "",
    val originalMimeType: String? = null,
)

/** A duration as either form a server sends, in milliseconds; zero when there is none or it cannot be read. */
internal fun durationMs(value: JsonElement?): Long {
    val primitive = value as? JsonPrimitive ?: return 0
    if (value is JsonNull) return 0
    primitive.longOrNull?.let { return it.coerceAtLeast(0) }
    // "h:mm:ss.fff", the older servers' form.
    val parts = primitive.content.split(':')
    if (parts.size != 3) return 0
    val hours = parts[0].toLongOrNull() ?: return 0
    val minutes = parts[1].toLongOrNull() ?: return 0
    val seconds = parts[2].toDoubleOrNull() ?: return 0
    return (hours * 3600_000 + minutes * 60_000 + (seconds * 1000).toLong()).coerceAtLeast(0)
}
