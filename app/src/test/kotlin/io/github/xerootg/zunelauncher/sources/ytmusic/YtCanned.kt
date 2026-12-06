package io.github.xerootg.zunelauncher.sources.ytmusic

/** Answers shaped as the interface's, written by hand: no test ever asks the real service. */
internal object YtCanned {
    private fun browse(id: String, type: String) =
        """{"browseEndpoint":{"browseId":"$id","browseEndpointContextSupportedConfigs":{"browseEndpointContextMusicConfig":{"pageType":"$type"}}}}"""

    private fun artistRun(name: String, id: String) = """{"text":"$name","navigationEndpoint":${browse(id, "MUSIC_PAGE_TYPE_ARTIST")}}"""

    private const val DOT = """{"text":" • "}"""

    private fun thumbs(url: String) = """{"musicThumbnailRenderer":{"thumbnail":{"thumbnails":[{"url":"$url=w60-h60","width":60},{"url":"$url=w226-h226","width":226}]}}}"""

    private fun tile(title: String, endpoint: String, subtitle: String, picture: String) =
        """{"musicTwoRowItemRenderer":{"title":{"runs":[{"text":"$title"}]},"subtitle":{"runs":[$subtitle]},
            "thumbnailRenderer":${thumbs(picture)},"navigationEndpoint":$endpoint}}"""

    private fun albumTile(id: String, title: String, artist: String, year: String) =
        tile(title, browse(id, "MUSIC_PAGE_TYPE_ALBUM"), """{"text":"Album"},$DOT,${artistRun(artist, "UC-$artist")},$DOT,{"text":"$year"}""", "https://lh3.googleusercontent.com/$id")

    private fun playlistTile(id: String, title: String, author: String) =
        tile(title, browse(id, "MUSIC_PAGE_TYPE_PLAYLIST"), """{"text":"Playlist"},$DOT,{"text":"$author"}""", "https://lh3.googleusercontent.com/$id")

    private fun songTile(videoId: String, title: String, artist: String) =
        tile(title, """{"watchEndpoint":{"videoId":"$videoId"}}""", artistRun(artist, "UC-$artist"), "https://i.ytimg.com/vi/$videoId/hq.jpg")

    private fun artistTile(id: String, name: String) =
        tile(name, browse(id, "MUSIC_PAGE_TYPE_ARTIST"), """{"text":"1M subscribers"}""", "https://lh3.googleusercontent.com/$id")

    private fun column(runs: String) = """{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[$runs]}}}"""

    /** A song row: title, then its artist, album and length where given, and its picture unless [pictured] is false. */
    fun songRow(videoId: String, title: String, artist: String?, album: Pair<String, String>?, length: String?, pictured: Boolean = true) =
        """{"musicResponsiveListItemRenderer":{
            ${if (pictured) """"thumbnail":${thumbs("https://i.ytimg.com/vi/$videoId")},""" else ""}
            "playlistItemData":{"videoId":"$videoId"},
            "flexColumns":[${column("""{"text":"$title"}""")}${artist?.let { ",${column(artistRun(it, "UC-$it") + (album?.let { (id, name) -> """,$DOT,{"text":"$name","navigationEndpoint":${browse(id, "MUSIC_PAGE_TYPE_ALBUM")}}""" } ?: ""))}" } ?: ",${column("")}"}],
            "fixedColumns":[${length?.let { """{"musicResponsiveListItemFixedColumnRenderer":{"text":{"runs":[{"text":"$it"}]}}}""" } ?: ""}]
        }}"""

    private fun singleColumn(sections: String) =
        """{"responseContext":{},"contents":{"singleColumnBrowseResultsRenderer":{"tabs":[{"tabRenderer":{"content":{"sectionListRenderer":{"contents":[$sections]}}}}]}}}"""

    private fun carousel(items: String) = """{"musicCarouselShelfRenderer":{"header":{},"contents":[$items]}}"""

    val home = singleColumn(
        listOf(
            carousel(listOf(songTile("v-1", "Quick pick", "Air"), albumTile("MPREb_a1", "Moon Safari", "Air", "1998")).joinToString(",")),
            carousel(listOf(playlistTile("VLPL-chill", "Chill mix", "YouTube Music"), artistTile("UC-x", "Someone")).joinToString(",")),
            """{"musicTastebuilderShelfRenderer":{}}""",
        ).joinToString(","),
    )

    val newReleases = singleColumn(
        """{"gridRenderer":{"items":[${albumTile("MPREb_n1", "New One", "Björk", "2026")},${albumTile("MPREb_n2", "New Two", "Low", "2026")},${playlistTile("VLPL-x", "Not an album", "Someone")}]}}""",
    )

    val charts = singleColumn(
        listOf(
            carousel(artistTile("UC-top", "Top artist")),
            carousel(listOf(songRow("c-1", "Number one", "Air", null, null), songRow("c-2", "Number two", "Low", null, null)).joinToString(",")),
        ).joinToString(","),
    )

    val moodsAndGenres = singleColumn(
        """{"gridRenderer":{"header":{"gridHeaderRenderer":{"title":{"runs":[{"text":"Genres"}]}}},"items":[
            {"musicNavigationButtonRenderer":{"buttonText":{"runs":[{"text":"Jazz"}]},"clickCommand":{"browseEndpoint":{"browseId":"FEmusic_moods_and_genres_category","params":"ggMPOg1uX1"}}}},
            {"musicNavigationButtonRenderer":{"buttonText":{"runs":[{"text":"Chill"}]},"clickCommand":{"browseEndpoint":{"browseId":"FEmusic_moods_and_genres_category","params":"ggMPOg1uX2"}}}}
        ]}}""",
    )

    val genrePage = singleColumn(carousel(listOf(playlistTile("VLPL-jazz", "Jazz classics", "YouTube Music"), albumTile("MPREb_j1", "Kind of Blue", "Miles Davis", "1959")).joinToString(",")))

    private fun searchShelf(rows: String, token: String?) =
        """{"responseContext":{},"contents":{"tabbedSearchResultsRenderer":{"tabs":[{"tabRenderer":{"content":{"sectionListRenderer":{"contents":[
            {"itemSectionRenderer":{"contents":[]}},
            {"musicShelfRenderer":{"contents":[$rows]${token?.let { ""","continuations":[{"nextContinuationData":{"continuation":"$it"}}]""" } ?: ""}}}
        ]}}}}]}}}"""

    val searchSongs = searchShelf(
        listOf(songRow("s-1", "La Femme d'Argent", "Air", "MPREb_a1" to "Moon Safari", "7:09"), songRow("s-2", "Sexy Boy", "Air", "MPREb_a1" to "Moon Safari", "4:58")).joinToString(","),
        token = "more-1",
    )

    val searchSongsMore =
        """{"responseContext":{},"continuationContents":{"musicShelfContinuation":{"contents":[${songRow("s-3", "Kelly Watch the Stars", "Air", "MPREb_a1" to "Moon Safari", "3:45")}]}}}"""

    val searchAlbums = searchShelf(
        """{"musicResponsiveListItemRenderer":{"thumbnail":${thumbs("https://lh3.googleusercontent.com/a1")},"navigationEndpoint":${browse("MPREb_a1", "MUSIC_PAGE_TYPE_ALBUM")},
            "flexColumns":[${column("""{"text":"Moon Safari"}""")},${column("""{"text":"Album"},$DOT,${artistRun("Air", "UC-air")},$DOT,{"text":"1998"}""")}]}}""",
        token = null,
    )

    val searchArtists = searchShelf(
        """{"musicResponsiveListItemRenderer":{"thumbnail":${thumbs("https://lh3.googleusercontent.com/air")},"navigationEndpoint":${browse("UC-air", "MUSIC_PAGE_TYPE_ARTIST")},
            "flexColumns":[${column("""{"text":"Air"}""")},${column("""{"text":"Artist"},$DOT,{"text":"2M subscribers"}""")}]}}""",
        token = null,
    )

    val searchNothing = """{"responseContext":{},"contents":{"tabbedSearchResultsRenderer":{"tabs":[{"tabRenderer":{"content":{"sectionListRenderer":{"contents":[
        {"itemSectionRenderer":{"contents":[{"messageRenderer":{"text":{"runs":[{"text":"No results"}]}}}]}}]}}}}]}}}"""

    fun header(title: String, strapline: String, subtitle: String, picture: String) =
        """{"musicResponsiveHeaderRenderer":{"title":{"runs":[{"text":"$title"}]},"straplineTextOne":{"runs":[$strapline]},
            "subtitle":{"runs":[$subtitle]},"thumbnail":${thumbs(picture)}}}"""

    fun twoColumn(header: String, shelf: String) =
        """{"responseContext":{},"contents":{"twoColumnBrowseResultsRenderer":{
            "tabs":[{"tabRenderer":{"content":{"sectionListRenderer":{"contents":[$header]}}}}],
            "secondaryContents":{"sectionListRenderer":{"contents":[$shelf]}}}}}"""

    // An album's own rows name neither its artist nor the album, and carry no picture.
    val album = twoColumn(
        header("Moon Safari", artistRun("Air", "UC-air"), """{"text":"Album"},$DOT,{"text":"1998"}""", "https://lh3.googleusercontent.com/a1"),
        """{"musicShelfRenderer":{"contents":[${songRow("t-1", "La Femme d'Argent", null, null, "7:09", pictured = false)},${songRow("t-2", "Sexy Boy", null, null, "4:58", pictured = false)}]}}""",
    )

    val playlist = twoColumn(
        header("Chill mix", """{"text":"YouTube Music"}""", """{"text":"Playlist"},$DOT,{"text":"2026"}""", "https://lh3.googleusercontent.com/chill"),
        """{"musicPlaylistShelfRenderer":{"contents":[
            ${songRow("p-1", "First", "Air", "MPREb_a1" to "Moon Safari", "3:00")},
            ${songRow("p-2", "Second", "Low", null, "4:00")},
            {"continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":{"token":"pl-more"}}}}]}}""",
    )

    val playlistMore = """{"responseContext":{},"onResponseReceivedActions":[{"appendContinuationItemsAction":{"continuationItems":[
        ${songRow("p-3", "Third", "Air", null, "5:00")},${songRow("p-1", "First again", "Air", null, "3:00")}]}}]}"""

    val next = """{"responseContext":{},"contents":{"singleColumnMusicWatchNextResultsRenderer":{"tabbedRenderer":{"watchNextTabbedResultsRenderer":{"tabs":[
        {"tabRenderer":{"content":{"musicQueueRenderer":{"content":{"playlistPanelRenderer":{"contents":[
            {"playlistPanelVideoRenderer":{"videoId":"s-1","title":{"runs":[{"text":"La Femme d'Argent"}]},
                "longBylineText":{"runs":[${artistRun("Air", "UC-air")},$DOT,{"text":"Moon Safari","navigationEndpoint":${browse("MPREb_a1", "MUSIC_PAGE_TYPE_ALBUM")}},$DOT,{"text":"1998"}]},
                "lengthText":{"runs":[{"text":"7:09"}]},"thumbnail":{"thumbnails":[{"url":"https://i.ytimg.com/vi/s-1/sd.jpg"}]}}}]}}}}}}]}}}}}"""

    // One entry of a queue: a song, its artist, its album and its length.
    private fun panelEntry(videoId: String, title: String, artist: String) =
        """{"playlistPanelVideoRenderer":{"videoId":"$videoId","title":{"runs":[{"text":"$title"}]},
            "longBylineText":{"runs":[${artistRun(artist, "UC-$artist")},$DOT,{"text":"Some Album","navigationEndpoint":${browse("MPREb_$videoId", "MUSIC_PAGE_TYPE_ALBUM")}},$DOT,{"text":"2001"}]},
            "lengthText":{"runs":[{"text":"3:30"}]},"thumbnail":{"thumbnails":[{"url":"https://i.ytimg.com/vi/$videoId/sd.jpg"}]}}}"""

    private fun panel(songs: List<Pair<String, String>>, artist: String, token: String?) =
        """"contents":[${songs.joinToString(",") { (id, title) -> panelEntry(id, title, artist) }},
            {"automixPreviewVideoRenderer":{"content":{"automixPlaylistVideoRenderer":{"navigationEndpoint":{"watchPlaylistEndpoint":{"playlistId":"RDAMVMauto"}}}}}}]
            ${token?.let { ""","continuations":[{"nextRadioContinuationData":{"continuation":"$it"}}]""" } ?: ""}"""

    /** The first piece of a mix: [songs] (each an id and a title) by [artist], with [token] for more when given. */
    fun mix(songs: List<Pair<String, String>>, artist: String, token: String?) =
        """{"responseContext":{},"contents":{"singleColumnMusicWatchNextResultsRenderer":{"tabbedRenderer":{"watchNextTabbedResultsRenderer":{"tabs":[
            {"tabRenderer":{"content":{"musicQueueRenderer":{"content":{"playlistPanelRenderer":{${panel(songs, artist, token)}}}}}}}]}}}}}"""

    /** A further piece of a mix, as the answer to its token. */
    fun mixMore(songs: List<Pair<String, String>>, artist: String, token: String?) =
        """{"responseContext":{},"continuationContents":{"playlistPanelContinuation":{${panel(songs, artist, token)}}}}"""

    /** Songs found by a search, each an id, a title and its artist. */
    fun songsFound(vararg songs: Triple<String, String, String>) =
        searchShelf(songs.joinToString(",") { (id, title, artist) -> songRow(id, title, artist, null, "3:30") }, token = null)

    /** A browsed page with nothing on it: an empty answer, not a changed one. */
    val emptyPage = singleColumn("")

    /** A browsed page whose sections are all of a kind this does not know, as after a shelf is renamed. */
    val renamedShelves = singleColumn("""{"musicCarouselShelfRendererV2":{"contents":[${albumTile("MPREb_n1", "New One", "Björk", "2026")}]}}""")

    /** A browsed page whose shelves hold only items of a kind this does not know, as after an item is renamed. */
    val renamedItems = singleColumn(carousel("""{"musicTwoRowItemRendererV2":{"title":{"runs":[{"text":"Moon Safari"}]}}}"""))

    /** Search results holding neither a shelf this knows nor the service's nothing-found message. */
    val searchRenamedShelf = """{"responseContext":{},"contents":{"tabbedSearchResultsRenderer":{"tabs":[{"tabRenderer":{"content":{"sectionListRenderer":{"contents":[
        {"musicShelfRendererV2":{"contents":[${songRow("s-1", "La Femme d'Argent", "Air", null, "7:09")}]}}]}}}}]}}}"""

    /** An album page with its header but no song shelf this knows. */
    val albumRenamedShelf = twoColumn(
        header("Moon Safari", artistRun("Air", "UC-air"), """{"text":"Album"},$DOT,{"text":"1998"}""", "https://lh3.googleusercontent.com/a1"),
        """{"musicPlaylistShelfRendererV2":{"contents":[${songRow("t-1", "La Femme d'Argent", null, null, "7:09")}]}}""",
    )

    private fun artistRows(artists: Array<out Pair<String, String>>) = artists.joinToString(",") { (name, id) ->
        """{"musicResponsiveListItemRenderer":{"thumbnail":${thumbs("https://lh3.googleusercontent.com/$id")},"navigationEndpoint":${browse(id, "MUSIC_PAGE_TYPE_ARTIST")},
            "flexColumns":[${column("""{"text":"$name"}""")},${column("""{"text":"Artist"},$DOT,{"text":"2M subscribers"}""")}]}}"""
    }

    /** Artists found by a search, each a name and the id of their page. */
    fun artistsFound(vararg artists: Pair<String, String>) = searchShelf(artistRows(artists), token = null)

    /** The first page of artists found by a search, with a token for more. */
    fun artistsFoundWithMore(vararg artists: Pair<String, String>) = searchShelf(artistRows(artists), token = "more-artists")

    /** The next page of artists found by a search. */
    fun artistsFoundMore(vararg artists: Pair<String, String>) =
        """{"responseContext":{},"continuationContents":{"musicShelfContinuation":{"contents":[${artistRows(artists)}]}}}"""

    /** A top song on an artist's own page, its album in the fourth column after the play count. */
    private fun fourColumnSong(videoId: String, title: String, artist: String, album: Pair<String, String>) =
        """{"musicResponsiveListItemRenderer":{
            "thumbnail":${thumbs("https://i.ytimg.com/vi/$videoId")},
            "playlistItemData":{"videoId":"$videoId"},
            "flexColumns":[${column("""{"text":"$title"}""")},${column(artistRun(artist, "UC-$artist"))},${column("""{"text":"12M plays"}""")},
                ${column("""{"text":"${album.second}","navigationEndpoint":${browse(album.first, "MUSIC_PAGE_TYPE_ALBUM")}}""")}]
        }}"""

    private fun carouselTitled(title: String, items: String) =
        """{"musicCarouselShelfRenderer":{"header":{"musicCarouselShelfBasicHeaderRenderer":{"title":{"runs":[{"text":"$title"}]}}},"contents":[$items]}}"""

    // An album on an artist's own shelf names no artist, only what it is and its year.
    private fun ownAlbumTile(id: String, title: String, year: String) =
        tile(title, browse(id, "MUSIC_PAGE_TYPE_ALBUM"), """{"text":"Album"},$DOT,{"text":"$year"}""", "https://lh3.googleusercontent.com/$id")

    /** An artist's page: header with picture and description, top songs, own albums and singles, an album they only appear on, and related artists. */
    fun artistPage(name: String) = artistPageOf(
        name,
        songs = listOf(songRow("a-1", "Sexy Boy", "Air", "MPREb_a1" to "Moon Safari", null), songRow("a-2", "Playground Love", null, null, null)).joinToString(","),
        albums = listOf(ownAlbumTile("MPREb_a1", "Moon Safari", "1998"), ownAlbumTile("MPREb_a2", "Talkie Walkie", "2004")).joinToString(","),
    )

    /** An artist's page whose top song lists its album in the fourth column. */
    val artistFourColumnSongs = artistPageOf(
        "Air",
        songs = fourColumnSong("a-1", "Sexy Boy", "Air", "MPREb_a1" to "Moon Safari"),
        albums = ownAlbumTile("MPREb_a1", "Moon Safari", "1998"),
    )

    /** An artist's page whose albums shelf holds only tiles of a kind this does not know. */
    val artistRenamedRecords = artistPageOf(
        "Air",
        songs = songRow("a-1", "Sexy Boy", "Air", "MPREb_a1" to "Moon Safari", null),
        albums = """{"musicTwoRowItemRendererV2":{"title":{"runs":[{"text":"Moon Safari"}]}}}""",
    )

    /** An artist's page whose header offers their mix under [playlistId]. */
    fun artistPageWithRadio(name: String, playlistId: String) = artistPageOf(
        name,
        songs = songRow("a-1", "Sexy Boy", "Air", "MPREb_a1" to "Moon Safari", null),
        albums = ownAlbumTile("MPREb_a1", "Moon Safari", "1998"),
        radio = """"startRadioButton":{"buttonRenderer":{"navigationEndpoint":{"watchPlaylistEndpoint":{"playlistId":"$playlistId","params":"wAEB"}}}},""",
    )

    private fun artistPageOf(name: String, songs: String, albums: String, radio: String = "") =
        """{"responseContext":{},
            "header":{"musicImmersiveHeaderRenderer":{$radio"title":{"runs":[{"text":"$name"}]},"description":{"runs":[{"text":"A short line."}]},
                "thumbnail":{"musicThumbnailRenderer":{"thumbnail":{"thumbnails":[
                    {"url":"https://lh3.googleusercontent.com/air-face=w540-h225","width":540},
                    {"url":"https://lh3.googleusercontent.com/air-face=w1080-h450","width":1080}]}}}}},
            "contents":{"singleColumnBrowseResultsRenderer":{"tabs":[{"tabRenderer":{"content":{"sectionListRenderer":{"contents":[
                {"musicShelfRenderer":{"title":{"runs":[{"text":"Top songs"}]},"contents":[$songs]}},
                ${carouselTitled("Albums", albums)},
                ${carouselTitled("Singles & EPs", ownAlbumTile("MPREb_s1", "Kelly Watch the Stars", "1998"))},
                ${carouselTitled("Appears on", albumTile("MPREb_x1", "Someone Else's Album", "Other", "2010"))},
                ${carouselTitled("Fans might also like", listOf(artistTile("UC-daft", "Daft Punk"), artistTile("UC-phoenix", "Phoenix")).joinToString(","))},
                {"musicDescriptionShelfRenderer":{"header":{"runs":[{"text":"About"}]},"description":{"runs":[{"text":"Air are a French duo."}]}}}
            ]}}}}]}}}"""

    /** An artist's page whose header is of a kind this does not know, as after it is renamed. */
    val artistRenamedHeader = """{"responseContext":{},"header":{"musicImmersiveHeaderRendererV2":{}},
        "contents":{"singleColumnBrowseResultsRenderer":{"tabs":[{"tabRenderer":{"content":{"sectionListRenderer":{"contents":[]}}}}]}}}"""

    /** An answer that no longer looks like any page this reads. */
    val unexpected = """{"responseContext":{},"contents":{"somethingNewRenderer":{"items":[]}}}"""
}
