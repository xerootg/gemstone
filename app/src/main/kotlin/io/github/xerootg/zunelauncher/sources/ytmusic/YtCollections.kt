package io.github.xerootg.zunelauncher.sources.ytmusic

import io.github.xerootg.zunelauncher.media.MediaSource

// A runaway list (or a service that keeps handing out tokens) is not read without end.
private const val MAX_READS = 100

/**
 * The album or playlist [key] with every song on it, each once: its first page, then read on as
 * far as [limit] goes. A long playlist comes in pieces. [signed] and [fresh] are as for
 * [YtMusicClient.browse], for every piece alike.
 */
internal suspend fun YtMusicClient.wholeCollection(
    key: String,
    signed: Boolean,
    fresh: Boolean = false,
    limit: Int = MediaSource.WITHIN_LIMIT,
): YtCollectionPage {
    val page = YtMusicParser.collection(browse(key, signed = signed, fresh = fresh), key)
    val songs = page.songs.items.toMutableList()
    val album = if (page.collection.kind == YtCollection.Kind.Album) page.collection.title else ""
    var token = page.songs.more
    var reads = 0
    while (token != null && songs.size < limit && reads++ < MAX_READS) {
        val more = YtMusicParser.collectionMore(browseMore(token, signed, fresh), page.collection.credit, album)
        songs += more.items
        token = more.more.takeIf { more.items.isNotEmpty() }
    }
    return YtCollectionPage(page.collection, YtList(songs.distinctBy { it.videoId }.take(limit), null))
}
