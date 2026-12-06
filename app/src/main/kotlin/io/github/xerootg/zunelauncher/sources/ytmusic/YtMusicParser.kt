/*
 * The answer shapes read here follow those read by InnerTune
 * (https://github.com/z-huang/InnerTune), Copyright (C) Zion Huang and contributors, itself
 * modified from ViMusic (https://github.com/vfsfitvnm/ViMusic), both under the GNU GPL v3.
 * See third_party/innertune/NOTICE. Telling an answer made for nobody signed in, and finding
 * the owner's ratings in an answer, follow Metrolist (https://github.com/MetrolistGroup/Metrolist),
 * Copyright (C) its contributors, also under the GNU GPL v3. See third_party/metrolist/NOTICE.
 * A mix's queue, its continuations and an artist's radio button are read as both of them read
 * them.
 */
package io.github.xerootg.zunelauncher.sources.ytmusic

import io.github.xerootg.zunelauncher.media.Rating
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** A song as the interface lists it. [durationMs] is zero when not given. */
internal data class YtSong(
    val videoId: String,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: String?,
    val durationMs: Long,
    val thumbnail: String?,
) : YtItem

/** An album, a playlist or an artist: something with a page of its own, named by [browseId]. */
internal data class YtCollection(
    val kind: Kind,
    val browseId: String,
    val title: String,
    val credit: String,
    val thumbnail: String?,
    val year: Int? = null,
) : YtItem {
    enum class Kind { Album, Playlist, Artist }
}

internal sealed interface YtItem

/**
 * An artist's page: their name, what is said of them, their picture in each size it comes in
 * (smallest first), their own albums and singles, their best-known songs, artists like them, and
 * where their mix is asked for, when the page offers one.
 */
internal data class YtArtistPage(
    val name: String,
    val description: String,
    val pictures: List<String>,
    val albums: List<YtCollection>,
    val songs: List<YtSong>,
    val related: List<YtCollection>,
    val radio: YtWatch? = null,
)

/** Where a queue is asked for: a playlist, the song in it to start from, and what it was named with. */
internal data class YtWatch(val videoId: String?, val playlistId: String, val params: String?)

/** A mood or genre, browsed by [browseId] with [params]. */
internal data class YtGenre(val browseId: String, val params: String?, val name: String)

/** Some of a list, and the token for the rest when there is more. */
internal data class YtList<T>(val items: List<T>, val more: String?)

/** An album's or playlist's page: what it is, its songs so far, and the token for more of them. */
internal data class YtCollectionPage(val collection: YtCollection, val songs: YtList<YtSong>)

/**
 * Reads the interface's answers. The containers every answer of a kind has (the section list, a
 * page's header, an album's song shelf) are required: without them the answer is not what this
 * reads, and the call fails as [YtMusicException.Kind.Changed]. One item missing a part it needs
 * is only left out, as the service mixes kinds of item this does not show into its shelves; but
 * an answer with things in it of which none is recognised also fails as Changed, as that is how a
 * renamed shelf or item looks. Only a truly empty answer (no sections, no rows, the service's own
 * "nothing found" message) reads as empty.
 */
internal object YtMusicParser {
    /** Every song and collection on every shelf of a browsed page, such as a genre's. */
    fun shelfItems(answer: JsonObject): List<YtItem> = shelves(answer).flatten()

    /**
     * The songs and collections of each shelf of a browsed page, such as the home page, shelf by
     * shelf, leaving out sections of kinds this does not show. One shelf of items this does not
     * show is left empty, as the service mixes such shelves in; a page where that is so of every
     * shelf is a page this no longer reads.
     */
    fun shelves(answer: JsonObject): List<List<YtItem>> {
        val sections = sections(answer)
        val known = sections.mapNotNull(::shelf).map { rows -> rows.filter { continuationToken(it) == null } }
        if (sections.isNotEmpty() && known.isEmpty()) changed("no shelf of a known kind")
        val read = known.map { rows -> rows.mapNotNull(::item) }
        if (known.any { it.isNotEmpty() } && read.all { it.isEmpty() }) changed("no known item")
        return read
    }

    /** The albums of the new releases page, which is one grid. */
    fun newReleases(answer: JsonObject): List<YtCollection> =
        shelfItems(answer).filterIsInstance<YtCollection>().filter { it.kind == YtCollection.Kind.Album }

    /** The songs of the charts: the first shelf that lists songs, as the charts order them. */
    fun charts(answer: JsonObject): List<YtSong> =
        shelves(answer).map { it.filterIsInstance<YtSong>() }.firstOrNull { it.isNotEmpty() }.orEmpty()

    /** Every mood and genre, each a button on one of the page's grids. */
    fun genres(answer: JsonObject): List<YtGenre> {
        val sections = sections(answer)
        val genres = sections.flatMap { section ->
            shelf(section).orEmpty().mapNotNull { element ->
                val button = element.at("musicNavigationButtonRenderer") ?: return@mapNotNull null
                val endpoint = button.at("clickCommand", "browseEndpoint") ?: return@mapNotNull null
                val name = text(button.at("buttonText")).ifBlank { return@mapNotNull null }
                YtGenre(endpoint.at("browseId").str() ?: return@mapNotNull null, endpoint.at("params").str(), name)
            }
        }
        if (sections.isNotEmpty() && genres.isEmpty()) changed("no known genre button")
        return genres
    }

    /** One page of a search narrowed to one kind, or the next page of it ([more] for an answer to a token). */
    fun search(answer: JsonObject, more: Boolean): YtList<YtItem> {
        val shelfObject = if (more) {
            answer.at("continuationContents", "musicShelfContinuation") ?: return appended(answer)?.let { (rows, token) -> YtList(items(rows, ::item), token) } ?: changed("search page")
        } else {
            val contents = answer.at("contents", "tabbedSearchResultsRenderer", "tabs", 0, "tabRenderer", "content", "sectionListRenderer", "contents").arr()
                ?: changed("search results")
            contents.lastOrNull { it.at("musicShelfRenderer") != null }?.at("musicShelfRenderer") ?: run {
                // Nothing found is an answer too: the results then hold the service's message and
                // no shelf. Results with neither are a shelf this no longer recognises.
                if (contents.isNotEmpty() && contents.none(::saysNothingFound)) changed("search shelf")
                return YtList(emptyList(), null)
            }
        }
        return YtList(items(shelfObject.at("contents").arr().orEmpty(), ::item), tokenOf(shelfObject))
    }

    /** An album's or a playlist's page, the songs read in its own order. */
    fun collection(answer: JsonObject, browseId: String): YtCollectionPage {
        val kind = if (browseId.startsWith("MPRE")) YtCollection.Kind.Album else YtCollection.Kind.Playlist
        val header = headerOf(answer) ?: changed("page header")
        val title = text(header.at("title")).ifBlank { changed("page title") }
        val credit = credit(runs(header.at("straplineTextOne")).ifEmpty { runs(header.at("subtitle")) })
        val year = year(runs(header.at("subtitle"))).takeIf { kind == YtCollection.Kind.Album }
        val collection = YtCollection(kind, browseId, title, credit, thumbnail(header), year)
        val shelf = songShelfOf(answer) ?: changed("song shelf")
        val album = if (kind == YtCollection.Kind.Album) title else ""
        val songs = items(shelf.at("contents").arr().orEmpty()) { song(it, credit, album, browseId.takeIf { kind == YtCollection.Kind.Album }) }
        return YtCollectionPage(collection, YtList(songs, tokenOf(shelf)))
    }

    /** More of a collection's songs, from an answer to its token. */
    fun collectionMore(answer: JsonObject, credit: String, album: String): YtList<YtSong> {
        val shelfObject = answer.at("continuationContents", "musicPlaylistShelfContinuation")
            ?: answer.at("continuationContents", "musicShelfContinuation")
        if (shelfObject != null) {
            return YtList(items(shelfObject.at("contents").arr().orEmpty()) { song(it, credit, album, null) }, tokenOf(shelfObject))
        }
        val (rows, token) = appended(answer) ?: changed("more songs")
        return YtList(items(rows) { song(it, credit, album, null) }, token)
    }

    /**
     * An artist's page. Its header is required; any of its shelves may be missing, as an artist
     * the service knows little of has few. Albums come from the shelves of the artist's own
     * records, the songs from its list of songs, and related artists from a shelf of nothing but
     * artists.
     */
    fun artist(answer: JsonObject): YtArtistPage {
        val header = answer.at("header", "musicImmersiveHeaderRenderer") ?: answer.at("header", "musicVisualHeaderRenderer") ?: changed("artist header")
        val name = text(header.at("title")).ifBlank { changed("artist name") }
        val sections = sections(answer)
        val description = sections.firstNotNullOfOrNull { it.at("musicDescriptionShelfRenderer", "description") }?.let(::text)
            ?: text(header.at("description"))
        val pictures = thumbnails(header).ifEmpty { sizes(header.at("foregroundThumbnail")) }
        val songs = sections.firstNotNullOfOrNull { it.at("musicShelfRenderer", "contents").arr() }
            ?.let { rows -> items(rows) { song(it, name, "", null) } }.orEmpty()
        val carousels = sections.mapNotNull { section ->
            val shelf = section.at("musicCarouselShelfRenderer") ?: return@mapNotNull null
            val heading = text(shelf.at("header", "musicCarouselShelfBasicHeaderRenderer", "title"))
            val rows = shelf.at("contents").arr().orEmpty()
            // A record shelf none of whose tiles are known has changed, and must not read as the
            // artist having no records; other shelves are only looked through.
            heading to if (heading in YtMusicInterface.ARTIST_RECORD_SHELVES) items(rows, ::item) else rows.filter { continuationToken(it) == null }.mapNotNull(::item)
        }
        val albums = carousels.filter { (heading, _) -> heading in YtMusicInterface.ARTIST_RECORD_SHELVES }
            .flatMap { (_, items) -> items.filterIsInstance<YtCollection>().filter { it.kind == YtCollection.Kind.Album } }
            .distinctBy { it.browseId }
        val related = carousels.map { (_, items) -> items }
            .firstOrNull { items -> items.isNotEmpty() && items.all { it is YtCollection && it.kind == YtCollection.Kind.Artist } }
            .orEmpty().filterIsInstance<YtCollection>()
        return YtArtistPage(name, description, pictures, albums, songs, related, radio(header))
    }

    // The header's radio button, where it is offered and not switched off: the playlist it plays.
    private fun radio(header: JsonElement): YtWatch? {
        val button = header.at("startRadioButton", "buttonRenderer") ?: return null
        if ((button.at("isDisabled") as? JsonPrimitive)?.content == "true") return null
        val endpoint = button.at("navigationEndpoint", "watchEndpoint") ?: button.at("navigationEndpoint", "watchPlaylistEndpoint") ?: return null
        val playlistId = endpoint.at("playlistId").str()?.takeIf { it.isNotBlank() } ?: return null
        return YtWatch(endpoint.at("videoId").str(), playlistId, endpoint.at("params").str())
    }

    /** One song, from what plays next after it, whose first entry is the song itself. */
    fun song(answer: JsonObject, videoId: String): YtSong {
        val panel = answer.at(*WATCH_PANEL, "contents").arr() ?: changed("song")
        val entries = panel.mapNotNull { it.at("playlistPanelVideoRenderer") }
        // Only the song asked for: another entry in its place would be played instead of it.
        val entry = entries.firstOrNull { it.at("videoId").str() == videoId } ?: changed("song entry")
        return panelSong(entry) ?: changed("song title")
    }

    /**
     * Some of a mix: the songs of the queue the interface answered with, or of the next piece of
     * it, and the token for more. Entries that are not songs (the preview of what plays after the
     * queue) are passed over; a queue holding others but no song this knows has changed.
     */
    fun mix(answer: JsonObject): YtList<YtSong> {
        val panel = answer.at("continuationContents", "playlistPanelContinuation") ?: answer.at(*WATCH_PANEL) ?: changed("mix")
        val rows = panel.at("contents").arr() ?: changed("mix contents")
        val listed = rows.filter { it.at("automixPreviewVideoRenderer") == null }
        val songs = listed.mapNotNull { row ->
            (row.at("playlistPanelVideoRenderer") ?: row.at("playlistPanelVideoWrapperRenderer", "primaryRenderer", "playlistPanelVideoRenderer"))?.let(::panelSong)
        }
        if (listed.isNotEmpty() && songs.isEmpty()) changed("no known mix entry")
        val token = panel.at("continuations").arr().orEmpty().firstNotNullOfOrNull {
            it.at("nextRadioContinuationData", "continuation").str() ?: it.at("nextContinuationData", "continuation").str()
        }
        return YtList(songs, token?.takeIf { it.isNotBlank() })
    }

    // One entry of a queue the interface answers a watch with; null without its id or title.
    private fun panelSong(entry: JsonElement): YtSong? {
        val byline = runs(entry.at("longBylineText"))
        val albumRun = byline.firstOrNull { it.pageType == YtMusicInterface.PAGE_ALBUM }
        return YtSong(
            videoId = entry.at("videoId").str() ?: return null,
            title = text(entry.at("title")).ifBlank { return null },
            artist = credit(byline),
            album = albumRun?.text.orEmpty(),
            albumId = albumRun?.browseId,
            durationMs = durationMs(text(entry.at("lengthText"))),
            thumbnail = thumbnail(entry),
        )
    }

    // Where the queue of an answer to a watch is.
    private val WATCH_PANEL = arrayOf<Any>(
        "contents", "singleColumnMusicWatchNextResultsRenderer", "tabbedRenderer", "watchNextTabbedResultsRenderer",
        "tabs", 0, "tabRenderer", "content", "musicQueueRenderer", "content", "playlistPanelRenderer",
    )

    /**
     * One list of the owner's library (liked songs, playlists, albums, artists): the songs and
     * collections on its one grid or shelf, and the token for more. A library with nothing in it
     * answers with a message instead, which reads as empty. Playlists start with a tile that makes
     * a new playlist, which leads to no page: tiles like it are passed over, but a list of several
     * of which none is known is a list this no longer reads.
     */
    fun library(answer: JsonObject): YtList<YtItem> {
        val sections = sections(answer)
        val shelf = sections.firstNotNullOfOrNull(::libraryShelf) ?: run {
            if (sections.isNotEmpty() && sections.none(::saysNothingFound)) changed("library shelf")
            return YtList(emptyList(), null)
        }
        return YtList(libraryItems(shelf.at("items").arr() ?: shelf.at("contents").arr().orEmpty()), tokenOf(shelf))
    }

    /** More of a library list, from an answer to its token. */
    fun libraryMore(answer: JsonObject): YtList<YtItem> {
        val shelf = answer.at("continuationContents", "gridContinuation") ?: answer.at("continuationContents", "musicShelfContinuation")
        if (shelf != null) return YtList(libraryItems(shelf.at("items").arr() ?: shelf.at("contents").arr().orEmpty()), tokenOf(shelf))
        val (rows, token) = appended(answer) ?: changed("more of the library")
        return YtList(libraryItems(rows), token)
    }

    // A library section's grid or shelf, on its own or inside an item section.
    private fun libraryShelf(section: JsonElement): JsonElement? {
        val inner = section.at("itemSectionRenderer", "contents", 0) ?: section
        return inner.at("gridRenderer") ?: inner.at("musicShelfRenderer")
    }

    private fun libraryItems(rows: List<JsonElement>): List<YtItem> {
        val listed = rows.filter { continuationToken(it) == null && it.at("continuationItemRenderer") == null }
        val found = listed.mapNotNull(::item)
        if (listed.size > 1 && found.isEmpty()) changed("no known library item")
        return found
    }

    /** The name of the signed-in account, from the account menu. */
    fun accountName(answer: JsonObject): String {
        val header = answer.at("actions", 0, "openPopupAction", "popup", "multiPageMenuRenderer", "header", "activeAccountHeaderRenderer")
            ?: changed("account header")
        return text(header.at("accountName")).ifBlank { changed("account name") }
    }

    /** Whether [answer] says it was made for nobody signed in. Silent answers say nothing either way. */
    fun loggedOut(answer: JsonObject): Boolean {
        val context = answer.at("responseContext")
        (context.at("mainAppWebResponseContext", "loggedOut") as? JsonPrimitive)?.takeIf { !it.isString }?.content?.toBooleanStrictOrNull()?.let { return it }
        return context.at("serviceTrackingParams").arr().orEmpty().any { service ->
            service.at("service").str() == YtMusicInterface.TRACKING_SERVICE &&
                service.at("params").arr().orEmpty().any { it.at("key").str() == YtMusicInterface.TRACKING_LOGGED_IN && it.at("value").str() == "0" }
        }
    }

    /**
     * The owner's rating of each song [answer] shows one for: a like button that names its song,
     * or one in the menu of a song's row. Songs it shows no rating of are not in the map.
     */
    fun votes(answer: JsonElement): Map<String, Rating> {
        val found = HashMap<String, Rating>()
        visitVotes(answer, null, found, 0)
        return found
    }

    private fun visitVotes(element: JsonElement, row: String?, found: MutableMap<String, Rating>, depth: Int) {
        // Answers nest deeply but not without end; a runaway one is not worth reading.
        if (depth > MAX_DEPTH) return
        when (element) {
            is JsonObject -> {
                element.at("likeButtonRenderer")?.let { button ->
                    val song = button.at("target", "videoId").str() ?: row
                    val rating = when (button.at("likeStatus").str()) {
                        YtMusicInterface.LIKE_STATUS_LIKE -> Rating.Liked
                        YtMusicInterface.LIKE_STATUS_DISLIKE -> Rating.Disliked
                        null -> null
                        else -> Rating.Neutral
                    }
                    if (song != null && rating != null) found[song] = rating
                }
                for ((name, child) in element) {
                    val within = when (name) {
                        "musicResponsiveListItemRenderer" -> child.at("playlistItemData", "videoId").str()
                        "playlistPanelVideoRenderer" -> child.at("videoId").str()
                        else -> row
                    }
                    visitVotes(child, within, found, depth + 1)
                }
            }
            is JsonArray -> element.forEach { visitVotes(it, row, found, depth + 1) }
            else -> Unit
        }
    }

    // The page's sections: a single column of tabs on most pages, a bare list on some.
    private fun sections(answer: JsonObject): JsonArray =
        answer.at("contents", "singleColumnBrowseResultsRenderer", "tabs", 0, "tabRenderer", "content", "sectionListRenderer", "contents").arr()
            ?: answer.at("contents", "sectionListRenderer", "contents").arr()
            ?: changed("sections")

    // The items of one section, whichever kind of shelf it is; null for a section of another kind.
    private fun shelf(section: JsonElement): List<JsonElement>? =
        section.at("musicCarouselShelfRenderer", "contents").arr()
            ?: section.at("gridRenderer", "items").arr()
            ?: section.at("musicShelfRenderer", "contents").arr()

    // What [read] makes of a shelf's rows, leaving out the token for more. Rows of which not one
    // is recognised are rows of a kind this no longer knows.
    private fun <T> items(rows: List<JsonElement>, read: (JsonElement) -> T?): List<T> {
        val listed = rows.filter { continuationToken(it) == null }
        val found = listed.mapNotNull(read)
        if (listed.isNotEmpty() && found.isEmpty()) changed("no known item")
        return found
    }

    // The section the service answers a search with when it found nothing: a message, perhaps
    // with a suggested spelling beside it.
    private fun saysNothingFound(section: JsonElement): Boolean =
        section.at("itemSectionRenderer", "contents").arr()?.any { it.at("messageRenderer") != null || it.at("musicMessageRenderer") != null } == true

    private fun item(element: JsonElement): YtItem? =
        element.at("musicTwoRowItemRenderer")?.let(::twoRow) ?: element.at("musicResponsiveListItemRenderer")?.let(::listItem)

    // A tile: a big picture, a title and a line under it.
    private fun twoRow(tile: JsonElement): YtItem? {
        val title = text(tile.at("title")).ifBlank { return null }
        val line = runs(tile.at("subtitle"))
        val endpoint = tile.at("navigationEndpoint")
        endpoint.at("watchEndpoint", "videoId").str()?.let { videoId ->
            return YtSong(videoId, title, credit(line), "", null, 0, thumbnail(tile))
        }
        return collectionOf(endpoint.at("browseEndpoint"), title, line, thumbnail(tile))
    }

    // A row: a small picture and columns of text.
    private fun listItem(row: JsonElement): YtItem? {
        val browse = row.at("navigationEndpoint", "browseEndpoint")
        if (browse != null) {
            val title = text(column(row, 0)).ifBlank { return null }
            return collectionOf(browse, title, runs(column(row, 1)), thumbnail(row))
        }
        return song(row, "", "", null)
    }

    private fun collectionOf(browse: JsonElement?, title: String, line: List<Run>, picture: String?): YtCollection? {
        val browseId = browse.at("browseId").str() ?: return null
        val kind = when (browse.at("browseEndpointContextSupportedConfigs", "browseEndpointContextMusicConfig", "pageType").str()) {
            YtMusicInterface.PAGE_ALBUM, YtMusicInterface.PAGE_AUDIOBOOK -> YtCollection.Kind.Album
            YtMusicInterface.PAGE_PLAYLIST -> YtCollection.Kind.Playlist
            YtMusicInterface.PAGE_ARTIST -> YtCollection.Kind.Artist
            else -> return null
        }
        val credit = if (kind == YtCollection.Kind.Artist) "" else credit(line)
        return YtCollection(kind, browseId, title, credit, picture, year(line).takeIf { kind == YtCollection.Kind.Album })
    }

    // A song row, wherever it is listed. Its artist falls back to [credit] and its album to
    // [album] (an album's own page lists neither on its rows).
    private fun song(element: JsonElement, credit: String, album: String, albumId: String?): YtSong? {
        val row = element.at("musicResponsiveListItemRenderer") ?: element
        val first = column(row, 0)
        val videoId = row.at("playlistItemData", "videoId").str()
            ?: runs(first).firstNotNullOfOrNull { it.videoId }
            ?: row.at("navigationEndpoint", "watchEndpoint", "videoId").str()
            ?: row.at("overlay", "musicItemThumbnailOverlayRenderer", "content", "musicPlayButtonRenderer", "playNavigationEndpoint", "watchEndpoint", "videoId").str()
            ?: return null
        val title = text(first).ifBlank { return null }
        val line = runs(column(row, 1))
        // The album is in whichever column links to it: the second or third in most lists, the
        // fourth on an artist's own top songs.
        val albumRun = row.at("flexColumns").arr().orEmpty().indices.drop(1).asSequence()
            .flatMap { runs(column(row, it)) }.firstOrNull { it.pageType == YtMusicInterface.PAGE_ALBUM }
        val duration = text(row.at("fixedColumns", 0, "musicResponsiveListItemFixedColumnRenderer", "text"))
            .ifBlank { text(row.at("fixedColumns", 0, "musicResponsiveListItemFlexColumnRenderer", "text")) }
            .ifBlank { groups(line).lastOrNull()?.joinToString("") { it.text }.orEmpty() }
        return YtSong(
            videoId = videoId,
            title = title,
            artist = credit(line).ifBlank { credit },
            album = albumRun?.text ?: album,
            albumId = albumRun?.browseId ?: albumId,
            durationMs = durationMs(duration),
            thumbnail = thumbnail(row),
        )
    }

    private fun column(row: JsonElement, index: Int) = row.at("flexColumns", index, "musicResponsiveListItemFlexColumnRenderer", "text")

    private fun headerOf(answer: JsonObject): JsonElement? {
        val first = answer.at("contents", "twoColumnBrowseResultsRenderer", "tabs", 0, "tabRenderer", "content", "sectionListRenderer", "contents", 0)
        return first.at("musicResponsiveHeaderRenderer")
            ?: first.at("musicEditablePlaylistDetailHeaderRenderer", "header", "musicResponsiveHeaderRenderer")
            ?: answer.at("header", "musicDetailHeaderRenderer")
    }

    private fun songShelfOf(answer: JsonObject): JsonElement? {
        val first = answer.at("contents", "twoColumnBrowseResultsRenderer", "secondaryContents", "sectionListRenderer", "contents", 0)
            ?: answer.at("contents", "singleColumnBrowseResultsRenderer", "tabs", 0, "tabRenderer", "content", "sectionListRenderer", "contents", 0)
        return first.at("musicPlaylistShelfRenderer") ?: first.at("musicShelfRenderer")
    }

    // Where a shelf says its next page is: in its own continuations, or as the last of its items.
    private fun tokenOf(shelf: JsonElement): String? =
        shelf.at("continuations", 0, "nextContinuationData", "continuation").str()
            ?: shelf.at("contents").arr()?.lastOrNull()?.let(::continuationToken)

    private fun continuationToken(element: JsonElement): String? =
        element.at("continuationItemRenderer", "continuationEndpoint", "continuationCommand", "token").str()

    // A newer form of an answer to a token: the items to append, the last of which may be the next token.
    private fun appended(answer: JsonObject): Pair<List<JsonElement>, String?>? {
        val items = answer.at("onResponseReceivedActions", 0, "appendContinuationItemsAction", "continuationItems").arr() ?: return null
        val token = items.lastOrNull()?.let(::continuationToken)
        return items.filter { continuationToken(it) == null } to token
    }

    // The last is the largest.
    private fun thumbnail(item: JsonElement?): String? = thumbnails(item).lastOrNull()

    // Every size of an item's picture, smallest first, as the interface lists them.
    private fun thumbnails(item: JsonElement?): List<String> = sizes(item.at("thumbnail") ?: item.at("thumbnailRenderer"))

    private fun sizes(holder: JsonElement?): List<String> {
        val list = holder.at("musicThumbnailRenderer", "thumbnail", "thumbnails").arr()
            ?: holder.at("croppedSquareThumbnailRenderer", "thumbnail", "thumbnails").arr()
            ?: holder.at("thumbnails").arr()
        return list.orEmpty().mapNotNull { it.at("url").str()?.takeIf { url -> url.startsWith("https://") } }
    }

    /** One run of text, and where it leads. */
    private class Run(val text: String, val browseId: String?, val pageType: String?, val videoId: String?)

    private fun runs(text: JsonElement?): List<Run> = text.at("runs").arr().orEmpty().mapNotNull { run ->
        val words = run.at("text").str() ?: return@mapNotNull null
        val endpoint = run.at("navigationEndpoint")
        Run(
            words,
            endpoint.at("browseEndpoint", "browseId").str(),
            endpoint.at("browseEndpoint", "browseEndpointContextSupportedConfigs", "browseEndpointContextMusicConfig", "pageType").str(),
            endpoint.at("watchEndpoint", "videoId").str(),
        )
    }

    private fun text(text: JsonElement?): String = runs(text).joinToString("") { it.text }.trim()

    private fun groups(line: List<Run>): List<List<Run>> {
        val groups = mutableListOf(mutableListOf<Run>())
        for (run in line) if (run.text == YtMusicInterface.SEPARATOR) groups.add(mutableListOf()) else groups.last().add(run)
        return groups.filter { it.isNotEmpty() }
    }

    /**
     * Who made an item, from its second line: the artists it links to, or else its first part
     * that is not the kind of item, a year, a count or a length.
     */
    private fun credit(line: List<Run>): String {
        val linked = line.filter { it.pageType == YtMusicInterface.PAGE_ARTIST || it.pageType == YtMusicInterface.PAGE_USER_CHANNEL }
        if (linked.isNotEmpty()) return linked.joinToString(", ") { it.text.trim() }
        return groups(line).map { group -> group.joinToString("") { it.text }.trim() }
            .firstOrNull { it.isNotEmpty() && it !in YtMusicInterface.KINDS && !isFigure(it) }.orEmpty()
    }

    private fun year(line: List<Run>): Int? =
        groups(line).lastOrNull()?.joinToString("") { it.text }?.trim()?.toIntOrNull()?.takeIf { it in 1000..9999 }

    /**
     * Whether a part of an item's line is a year, a count or a length rather than a name: "2019",
     * "1.2M views", "12 songs", "3:45" or "1 hr 5 min" are; "2Pac" and "50 Cent" are not.
     */
    fun isFigure(part: String): Boolean {
        if (YEAR.matches(part) || durationMs(part) > 0) return true
        val words = part.lowercase().split(' ').filter { it.isNotEmpty() }
        if (words.size < 2 || !NUMBER.matches(words[0])) return false
        val word = words[1]
        return word in YtMusicInterface.COUNTS || (word in YtMusicInterface.LENGTHS && words.drop(1).all { it in YtMusicInterface.LENGTHS || NUMBER.matches(it) })
    }

    private val YEAR = Regex("""\d{4}""")

    // A number as a count is written: "12", "1,204", "1.2k", "3M", "50+".
    private val NUMBER = Regex("""[\d.,]+[kmb]?\+?""")

    /** "3:45" or "1:02:03" in milliseconds; zero for anything else. */
    fun durationMs(text: String): Long {
        val parts = text.trim().split(':').map { it.toLongOrNull() ?: return 0 }
        if (parts.size !in 2..3) return 0
        return parts.fold(0L) { total, part -> total * 60 + part } * 1000
    }

    private fun changed(what: String): Nothing = throw YtMusicException(YtMusicException.Kind.Changed, "unexpected answer: $what")

    private const val MAX_DEPTH = 64

}

/** The element at [path], each step a key of an object or a place in an array; null where there is none. */
internal fun JsonElement?.at(vararg path: Any): JsonElement? {
    var here = this
    for (step in path) {
        here = when (step) {
            is String -> (here as? JsonObject)?.get(step)
            is Int -> (here as? JsonArray)?.getOrNull(step)
            else -> null
        } ?: return null
    }
    return here
}

internal fun JsonElement?.arr(): JsonArray? = this as? JsonArray

internal fun JsonElement?.str(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.content
