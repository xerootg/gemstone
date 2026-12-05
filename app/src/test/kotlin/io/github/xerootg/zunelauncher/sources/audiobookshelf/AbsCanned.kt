package io.github.xerootg.zunelauncher.sources.audiobookshelf

import java.util.Base64

/** Canned server answers, shaped as Audiobookshelf's API reference and server show them. */
object AbsCanned {
    val status = """{"app":"audiobookshelf","serverVersion":"2.38.0","isInit":true,"language":"en-us","authMethods":["local"],"authFormData":{}}"""

    /** A server from before it named itself in its status. */
    val oldStatus = """{"isInit":true,"language":"en-us"}"""

    val notSetUp = """{"app":"audiobookshelf","serverVersion":"2.38.0","isInit":false,"language":"en-us"}"""

    /** A token with an expiry, shaped as the server makes them; only its middle part is read. */
    fun jwt(expSeconds: Long, kind: String = "access"): String {
        val enc = Base64.getUrlEncoder().withoutPadding()
        val head = enc.encodeToString("""{"alg":"HS256","typ":"JWT"}""".toByteArray())
        val body = enc.encodeToString("""{"userId":"u-1","username":"owner","type":"$kind","iat":1,"exp":$expSeconds}""".toByteArray())
        return "$head.$body.c2lnbmF0dXJl"
    }

    /** A sign-in answer from a server that gives short-lived tokens with a refresh token. */
    fun login(access: String = "acc-1", refresh: String? = "ref-1") =
        """{"user":{"id":"u-1","username":"owner","type":"user","token":"old-1","accessToken":"$access","refreshToken":${refresh?.let { "\"$it\"" } ?: "null"},"mediaProgress":[]},"userDefaultLibraryId":"lib-b","serverSettings":{"id":"server-settings","sortingIgnorePrefix":false,"version":"2.38.0"},"Source":"docker"}"""

    /** A sign-in answer from an older server: one token that never expires. */
    val oldLogin = """{"user":{"id":"u-1","username":"owner","type":"user","token":"old-1","mediaProgress":[]},"serverSettings":{"version":"2.2.5"}}"""

    /** "Who am I", with places in the second book and the first episode, and the server set to sort without "the". */
    val authorize = """{"user":{"id":"u-1","username":"owner","mediaProgress":[
        {"id":"li-b1","libraryItemId":"li-b1","episodeId":null,"duration":36000.5,"progress":0.25,"currentTime":9000.25,"isFinished":false},
        {"id":"li-b2","libraryItemId":"li-b2","episodeId":null,"duration":100,"progress":1,"currentTime":40,"isFinished":true},
        {"id":"li-p0-ep-2","libraryItemId":"li-p0","episodeId":"ep-2","duration":1454.2,"progress":0.4,"currentTime":600.5,"isFinished":false},
        {"id":"li-p0-ep-1","libraryItemId":"li-p0","episodeId":"ep-1","duration":1200,"progress":1,"currentTime":1200,"isFinished":true}
    ]},"serverSettings":{"sortingIgnorePrefix":true,"version":"2.38.0"}}"""

    val libraries = """{"libraries":[
        {"id":"lib-b","name":"Audiobooks","mediaType":"book","folders":[],"displayOrder":1},
        {"id":"lib-p","name":"Podcasts","mediaType":"podcast","folders":[],"displayOrder":2}
    ]}"""

    /** A page of books, minified, the first [count] of [names]; those in [ebooks] have no audio. */
    fun books(vararg names: String, total: Int = names.size, ebooks: Set<String> = emptySet()) = page(
        names.mapIndexed { i, name ->
            val tracks = if (name in ebooks) ""","numTracks":0""" else ""
            val ignore = if (name.startsWith("The ")) name.removePrefix("The ") + ", The" else name
            val cover = if (i == 0) "null" else "\"/audiobooks/$name/cover.jpg\""
            """{"id":"li-b$i","libraryId":"lib-b","mediaType":"book","media":{"metadata":{"title":"$name","titleIgnorePrefix":"$ignore","authorName":"Author $i","narratorName":"Reader $i","seriesName":null},"coverPath":$cover,"numChapters":2,"duration":36000.5$tracks}}"""
        },
        total,
    )

    fun podcasts(vararg names: String) = page(
        names.mapIndexed { i, name ->
            """{"id":"li-p$i","libraryId":"lib-p","mediaType":"podcast","media":{"metadata":{"title":"$name","titleIgnorePrefix":"$name","author":"Host $i"},"coverPath":"/podcasts/$name/cover.jpg","numEpisodes":${3 + i}}}"""
        },
        names.size,
    )

    /** A book in full: two chapters. */
    val book = """{"id":"li-b1","mediaType":"book","media":{"metadata":{"title":"The Hobbit","titleIgnorePrefix":"Hobbit, The","authorName":"J. R. R. Tolkien","narratorName":"Andy Serkis"},"coverPath":"/c.jpg","duration":36000.5,
        "chapters":[{"id":0,"start":0,"end":1800.5,"title":"An Unexpected Party"},{"id":1,"start":1800.5,"end":36000.5,"title":""}]}}"""

    /** A podcast in full: three episodes out of date order, with HTML notes. */
    val podcast = """{"id":"li-p0","mediaType":"podcast","media":{"metadata":{"title":"Night Vale","author":"Night Vale Presents"},"coverPath":"/p.jpg","episodes":[
        {"id":"ep-1","title":"1 - Pilot","publishedAt":1339761600000,"description":"<p>A new dog park &amp; a <b>scientist</b>.</p><p>Weather:&#32;rain</p>","audioFile":{"duration":1200}},
        {"id":"ep-3","title":"3 - Station","publishedAt":1341576000000,"duration":1500.25},
        {"id":"ep-2","title":"2 - Glow Cloud","publishedAt":1340668800000,"duration":1454.2}
    ]}}"""

    /** A book's listening session: two files, named by path from the server's root. */
    val bookSession = """{"id":"play-1","libraryItemId":"li-b1","mediaType":"book","duration":36000.5,"currentTime":9000.25,"playMethod":0,
        "audioTracks":[{"index":1,"startOffset":0,"duration":1800.5,"title":"01.mp3","contentUrl":"/api/items/li-b1/file/101","mimeType":"audio/mpeg"},
                       {"index":2,"startOffset":1800.5,"duration":34200,"title":"02.mp3","contentUrl":"/api/items/li-b1/file/102","mimeType":"audio/mpeg"}]}"""

    val episodeSession = """{"id":"play-2","libraryItemId":"li-p0","episodeId":"ep-2","mediaType":"podcast","duration":1454.2,
        "audioTracks":[{"index":1,"startOffset":0,"duration":1454.2,"contentUrl":"/api/items/li-p0/file/7","mimeType":"audio/mpeg"}]}"""

    private fun page(items: List<String>, total: Int) =
        """{"results":[${items.joinToString(",")}],"total":$total,"limit":100,"page":0,"sortBy":"media.metadata.title","sortDesc":false,"mediaType":"book","minified":true}"""
}
