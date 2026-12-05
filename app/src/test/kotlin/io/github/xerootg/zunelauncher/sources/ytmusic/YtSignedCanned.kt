package io.github.xerootg.zunelauncher.sources.ytmusic

/**
 * Signed-in answers shaped as the interface's, written by hand, and a session made up for the
 * tests: no test ever asks the real service, and no test holds a real session.
 */
internal object YtSignedCanned {
    /** A browser view's cookies after a made-up sign-in: the session's own, and some that are not. */
    const val BROWSER_COOKIES = "PREF=f6=40000000; SID=made-up-sid; SAPISID=made-up-sapisid/Abc; " +
        "__Secure-3PAPISID=made-up-3p; VISITOR_INFO1_LIVE=visitor; YSC=tracker; LOGIN_INFO=made-up-login"

    /** A value of the session, to look for where it must not be. */
    const val SECRET_PART = "made-up-sapisid/Abc"

    const val ACCOUNT_NAME = "Test Listener"

    val accountMenu = """{"responseContext":{},"actions":[{"openPopupAction":{"popup":{"multiPageMenuRenderer":{"header":
        {"activeAccountHeaderRenderer":{"accountName":{"runs":[{"text":"$ACCOUNT_NAME"}]}}}}}}}]}"""

    val accountMenuChanged = """{"responseContext":{},"actions":[{"somethingElse":{}}]}"""

    private fun singleColumn(sections: String, context: String = "{}") =
        """{"responseContext":$context,"contents":{"singleColumnBrowseResultsRenderer":{"tabs":[{"tabRenderer":{"content":{"sectionListRenderer":{"contents":[$sections]}}}}]}}}"""

    // A song row with its own like button in its menu, as the library lists songs.
    private fun likedRow(videoId: String, title: String) = YtCanned.songRow(videoId, title, "Air", null, "3:00")
        .replaceFirst("\"playlistItemData\"", """"menu":{"menuRenderer":{"topLevelButtons":[{"likeButtonRenderer":{"likeStatus":"LIKE"}}]}},"playlistItemData"""")

    /** The account's liked music playlist holding [videoIds], as its own playlist page shows it. */
    fun likedMusic(videoIds: Collection<String>) = YtCanned.twoColumn(
        YtCanned.header("Liked music", """{"text":"Test Listener"}""", """{"text":"Auto playlist"}""", "https://lh3.googleusercontent.com/liked"),
        """{"musicPlaylistShelfRenderer":{"contents":[${videoIds.joinToString(",") { likedRow(it, "Liked $it") }}]}}""",
    )

    /** The library's songs list, which also holds songs only saved with an album: never read as likes. */
    val librarySongs = singleColumn(
        """{"musicShelfRenderer":{"contents":[${YtCanned.songRow("saved-only", "Saved with an album", "Air", null, "3:00")}]}}""",
    )

    private fun tile(id: String, title: String, type: String) =
        """{"musicTwoRowItemRenderer":{"title":{"runs":[{"text":"$title"}]},"subtitle":{"runs":[{"text":"Someone"}]},
            "navigationEndpoint":{"browseEndpoint":{"browseId":"$id","browseEndpointContextSupportedConfigs":{"browseEndpointContextMusicConfig":{"pageType":"$type"}}}}}}"""

    // The library's playlists: first the tile that makes a new one, which leads to no page.
    val libraryPlaylists = singleColumn(
        """{"itemSectionRenderer":{"contents":[{"gridRenderer":{"items":[
            {"musicTwoRowItemRenderer":{"title":{"runs":[{"text":"New playlist"}]},"navigationEndpoint":{"createPlaylistEndpoint":{}}}},
            ${tile("VLLM", "Liked music", "MUSIC_PAGE_TYPE_PLAYLIST")},${tile("VLPL-mine", "Road trip", "MUSIC_PAGE_TYPE_PLAYLIST")}]}}]}}""",
    )

    /** A home page the service made for nobody signed in. */
    val loggedOutHome = singleColumn(
        """{"musicCarouselShelfRenderer":{"header":{},"contents":[${tile("MPREb_x", "Anyone's pick", "MUSIC_PAGE_TYPE_ALBUM")}]}}""",
        """{"serviceTrackingParams":[{"service":"GFEEDBACK","params":[{"key":"logged_in","value":"0"}]}]}""",
    )

    /** What plays next after "s-1", with the owner's rating of it on the player's like button. */
    val nextDisliked = YtCanned.next.replaceFirst(
        "\"contents\":{\"singleColumnMusicWatchNextResultsRenderer\"",
        """"playerOverlays":{"playerOverlayRenderer":{"actions":[{"likeButtonRenderer":{"target":{"videoId":"s-1"},"likeStatus":"DISLIKE"}}]}},"contents":{"singleColumnMusicWatchNextResultsRenderer"""",
    )

    const val liked = """{"responseContext":{}}"""
}
