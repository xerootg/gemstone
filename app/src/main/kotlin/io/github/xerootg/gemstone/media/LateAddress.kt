package io.github.xerootg.gemstone.media

import java.net.URLDecoder
import java.net.URLEncoder

/**
 * Addresses that only name what to load and from which source. A server source hands these
 * out as a track's URI and an album's artwork instead of its real addresses, which carry a
 * token: queued items can be read by any app with notification access, so the real address
 * is asked of the source only inside the player or the artwork loader, at the moment of
 * loading, and never stored.
 *
 * A track's is `zunemedia:` and its [MediaId]; artwork is `zuneart:`, the source and the
 * source's own key. Both are percent-encoded so any key survives being a URI. One file of an
 * item kept in several ([StreamPart]) adds `/` and its place, which the encoding never yields.
 * The schemes are from before the project was renamed and stay, as kept items and exports
 * hold addresses made with them.
 */
object LateAddress {
    const val MEDIA = "zunemedia"
    const val ART = "zuneart"

    fun media(id: MediaId): String = "$MEDIA:${encode(id.encoded)}"

    fun art(source: String, key: String): String = "$ART:${encode("$source:$key")}"

    /** The address of file [index] of the item [id], which its source keeps in several. */
    fun part(id: MediaId, index: Int): String = "${media(id)}/$index"

    /** The item a [media] or [part] address names, or null for any other address. */
    fun mediaOf(address: String): MediaId? =
        address.removePrefixOrNull("$MEDIA:")?.substringBefore('/')?.let { decode(it) }?.let(MediaId::decode)

    /** Which file of its item a [part] address names; zero for a plain [media] address. */
    fun partOf(address: String): Int =
        address.removePrefixOrNull("$MEDIA:")?.substringAfter('/', "")?.toIntOrNull()?.takeIf { it >= 0 } ?: 0

    /** The source name of an [art] address, or null for any other address. */
    fun artSourceOf(address: String): String? = artParts(address)?.first

    /** The source's own key of an [art] address, or null for any other address. */
    fun artKeyOf(address: String): String? = artParts(address)?.second

    fun isLate(address: String): Boolean = address.startsWith("$MEDIA:") || address.startsWith("$ART:")

    private fun artParts(address: String): Pair<String, String>? {
        val text = address.removePrefixOrNull("$ART:")?.let { decode(it) } ?: return null
        val at = text.indexOf(':')
        if (at <= 0) return null
        return text.substring(0, at) to text.substring(at + 1)
    }

    private fun String.removePrefixOrNull(prefix: String) = if (startsWith(prefix)) substring(prefix.length) else null

    private fun encode(text: String) = URLEncoder.encode(text, "UTF-8")

    // A malformed escape is not ours: treat it as no address at all.
    private fun decode(text: String) = try {
        URLDecoder.decode(text, "UTF-8")
    } catch (e: IllegalArgumentException) {
        null
    }
}
