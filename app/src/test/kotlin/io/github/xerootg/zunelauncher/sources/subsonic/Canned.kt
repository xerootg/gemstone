package io.github.xerootg.zunelauncher.sources.subsonic

/** Canned server answers, shaped as the API documentation shows them. */
object Canned {
    private fun ok(body: String) =
        """{"subsonic-response":{"status":"ok","version":"1.16.1","type":"navidrome","serverVersion":"0.5x","openSubsonic":true$body}}"""

    fun failed(code: Int, message: String = "") =
        """{"subsonic-response":{"status":"failed","version":"1.16.1","error":{"code":$code,"message":"$message"}}}"""

    val ping = ok("")

    val wrongPassword = failed(40, "Wrong username or password")

    val noTokens = failed(41, "Token authentication not supported for LDAP users")

    val notFound = failed(70, "The requested data was not found")

    fun extensions(vararg names: String) =
        ok(""","openSubsonicExtensions":[${names.joinToString(",") { """{"name":"$it","versions":[1]}""" }}]""")

    val artists = ok(
        ""","artists":{"ignoredArticles":"The An A","index":[
            {"name":"B","artist":[{"id":"ar-2","name":"Björk","albumCount":3}]},
            {"name":"A","artist":[{"id":"ar-1","name":"Air","albumCount":1,"coverArt":"ar-1"}]}
        ]}""",
    )

    val artist = ok(
        ""","artist":{"id":"ar-1","name":"Air","album":[
            {"id":"al-2","name":"Talkie Walkie","artist":"Air","year":2004,"songCount":2,"coverArt":"al-2"},
            {"id":"al-1","name":"Moon Safari","artist":"Air","year":1998,"songCount":1,"coverArt":"al-1"}
        ]}""",
    )

    // Songs out of order, one untagged for track, to check album order.
    val album = ok(
        ""","album":{"id":"al-2","name":"Talkie Walkie","artist":"Air","year":2004,"songCount":3,"coverArt":"al-2","song":[
            {"id":"s-3","title":"Alpha Beta Gaga","album":"Talkie Walkie","albumId":"al-2","artist":"Air","artistId":"ar-1","track":2,"discNumber":1,"duration":278,"coverArt":"al-2","isVideo":false},
            {"id":"s-2","title":"Venus","album":"Talkie Walkie","albumId":"al-2","artist":"Air","artistId":"ar-1","track":1,"discNumber":1,"duration":239,"coverArt":"al-2"},
            {"id":"s-9","title":"Bonus","album":"Talkie Walkie","albumId":"al-2","artist":"Air","artistId":"ar-1","discNumber":1,"duration":60}
        ]}""",
    )

    val oneAlbum = ok(
        ""","album":{"id":"al-1","name":"Moon Safari","artist":"Air","songCount":1,"song":[
            {"id":"s-1","title":"La Femme d'Argent","albumId":"al-1","artist":"Air","artistId":"ar-1","track":1,"duration":429}
        ]}""",
    )

    fun albumList(vararg names: String) = ok(
        ""","albumList2":{"album":[${names.joinToString(",") { """{"id":"al-$it","name":"$it","artist":"Someone","songCount":10,"coverArt":"al-$it"}""" }}]}""",
    )

    // Titles in [videos] come back marked as videos, as some servers list them among songs.
    fun songs(key: String, vararg titles: String, videos: Set<String> = emptySet()) = ok(
        ""","$key":{"song":[${titles.joinToString(",") { """{"id":"s-$it","title":"$it","album":"A","albumId":"al-1","artist":"B","artistId":"ar-1","duration":100,"isVideo":${it in videos}}""" }}]}""",
    )

    val genres = ok(""","genres":{"genre":[{"value":"Rock","songCount":10,"albumCount":2},{"value":"","songCount":1,"albumCount":1},{"value":"Electronic","songCount":4,"albumCount":1}]}""")

    // An older server: numbers where newer ones send text.
    val numericIds = ok(""","artists":{"index":[{"name":"A","artist":[{"id":12,"name":"Air","albumCount":1}]}]}""")
}
