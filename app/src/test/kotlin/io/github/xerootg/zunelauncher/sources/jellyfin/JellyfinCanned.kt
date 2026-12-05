package io.github.xerootg.zunelauncher.sources.jellyfin

/** Canned server answers, shaped as Jellyfin's API documentation shows them. */
object JellyfinCanned {
    val publicInfo = """{"LocalAddress":"http://films.example.org:8096","ServerName":"Living Room","Version":"10.10.7","ProductName":"Jellyfin Server","OperatingSystem":"","Id":"f00dfeed","StartupWizardCompleted":true}"""

    val authenticated = """{"User":{"Name":"owner","ServerId":"f00dfeed","Id":"u-1","HasPassword":true},"SessionInfo":{},"AccessToken":"tok-123","ServerId":"f00dfeed"}"""

    /** Films by name; the second partly watched, the third watched to the end. */
    fun films(vararg names: String) = items(
        names.mapIndexed { i, name ->
            val data = when (i) {
                1 -> """{"PlaybackPositionTicks":25200000000,"Played":false}"""
                2 -> """{"PlaybackPositionTicks":0,"Played":true}"""
                else -> """{"PlaybackPositionTicks":0,"Played":false}"""
            }
            """{"Name":"$name","SortName":"${sortName(name)}","Id":"m-$i","Type":"Movie","ProductionYear":${1990 + i},"RunTimeTicks":67230000000,"ImageTags":{"Primary":"tag$i"},"UserData":$data}"""
        },
    )

    fun shows(vararg names: String) = items(
        names.mapIndexed { i, name -> """{"Name":"$name","SortName":"${sortName(name)}","Id":"sh-$i","Type":"Series","ProductionYear":2008,"ImageTags":{"Primary":"p$i"}}""" },
    )

    val seasons = items(
        listOf(
            """{"Name":"Season 1","Id":"se-1","Type":"Season","IndexNumber":1,"ChildCount":7,"SeriesId":"sh-0","SeriesPrimaryImageTag":"p0","ImageTags":{"Primary":"s1"}}""",
            """{"Name":"Season 2","Id":"se-2","Type":"Season","IndexNumber":2,"ChildCount":1,"SeriesId":"sh-0","SeriesPrimaryImageTag":"p0","ImageTags":{}}""",
        ),
    )

    val episodes = items(
        listOf(
            """{"Name":"Pilot","Id":"ep-1","Type":"Episode","IndexNumber":1,"ParentIndexNumber":1,"RunTimeTicks":34800000000,"SeriesName":"Breaking Bad","SeriesId":"sh-0","SeriesPrimaryImageTag":"p0","ImageTags":{"Primary":"e1"},"UserData":{"PlaybackPositionTicks":0,"Played":true}}""",
            """{"Name":"Cat's in the Bag...","Id":"ep-2","Type":"Episode","IndexNumber":2,"RunTimeTicks":28800000000,"SeriesName":"Breaking Bad","SeriesId":"sh-0","SeriesPrimaryImageTag":"p0","ImageTags":{},"UserData":{"PlaybackPositionTicks":6000000000,"Played":false}}""",
        ),
    )

    val directPlay = """{"MediaSources":[{"Id":"ms-1","Container":"mkv","SupportsDirectPlay":true,"SupportsDirectStream":true,"SupportsTranscoding":true}],"PlaySessionId":"ps-1"}"""

    val transcode =
        """{"MediaSources":[{"Id":"ms-1","Container":"avi","SupportsDirectPlay":false,"SupportsDirectStream":false,"SupportsTranscoding":true,""" +
            """"TranscodingUrl":"/videos/m-0/master.m3u8?DeviceId=d&MediaSourceId=ms-1&PlaySessionId=ps-2","TranscodingSubProtocol":"hls","TranscodingContainer":"ts"}],"PlaySessionId":"ps-2"}"""

    val notAllowed = """{"MediaSources":[],"ErrorCode":"NotAllowed"}"""

    /** The sort name the server makes by default: lower case, without a leading article. */
    fun sortName(name: String) = name.lowercase().removePrefix("the ").removePrefix("an ").removePrefix("a ")

    private fun items(list: List<String>) = """{"Items":[${list.joinToString(",")}],"TotalRecordCount":${list.size},"StartIndex":0}"""
}
