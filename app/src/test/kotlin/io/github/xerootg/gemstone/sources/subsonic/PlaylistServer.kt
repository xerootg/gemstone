package io.github.xerootg.gemstone.sources.subsonic

import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest

/**
 * A stand-in server that keeps playlists and stars the way the API describes them, so rating
 * tests can check what ends up on it rather than the exact calls. [down] makes every call
 * fail as a server error would, and [refuse] only the calls it picks. A list with no owner is
 * sent without one and belongs to "owner". [quietMissing] answers a missing playlist with no
 * playlist rather than an error, as some servers do, and [plainMissing] with a bare HTTP 404, as
 * others do. [bareCreate] answers a new playlist with
 * its head but no songs. A list named in [vanished] is still listed but not found when asked
 * for, as one deleted between the two calls. Artists are the canned list.
 */
class PlaylistServer : Dispatcher() {
    class ServerList(val id: String, var name: String, val owner: String?, val songs: MutableList<String> = ArrayList())

    val lists = ArrayList<ServerList>()
    val starred = HashSet<String>()
    val calls = ArrayList<String>()
    var down = false
    var refuse: (String) -> Boolean = { false }
    var quietMissing = false
    var plainMissing = false
    var bareCreate = false
    var keyUser: String? = null
    var vanished = emptySet<String>()
    private var next = 1

    fun add(name: String, owner: String?, vararg songs: String) = ServerList("pl-${next++}", name, owner, songs.toMutableList()).also { lists += it }

    fun own(name: String) = lists.filter { it.name == name && (it.owner ?: "owner") == "owner" }

    @Synchronized
    override fun dispatch(request: RecordedRequest): MockResponse {
        val url = request.requestUrl!!
        val endpoint = url.encodedPath.removePrefix("/rest/").removeSuffix(".view")
        calls += endpoint
        if (down || refuse(endpoint)) return MockResponse().setResponseCode(500)
        // Whoever signed in: a token's user, or the user an API key belongs to.
        val user = url.queryParameter("u") ?: keyUser
        fun param(name: String) = url.queryParameter(name)
        fun all(name: String) = url.queryParameterValues(name).filterNotNull()
        val body = when (endpoint) {
            "tokenInfo" -> ok(""","tokenInfo":{"username":"$keyUser"}""")
            "getPlaylists" -> ok(""","playlists":{"playlist":[${lists.joinToString(",") { head(it) }}]}""")
            "getPlaylist" -> lists.firstOrNull { it.id == param("id") && it.id !in vanished }?.let { ok(""","playlist":${full(it)}""") }
                ?: if (plainMissing) return MockResponse().setResponseCode(404) else if (quietMissing) ok("") else Canned.notFound
            "createPlaylist" -> add(param("name")!!, user!!, *all("songId").toTypedArray()).let { ok(""","playlist":${if (bareCreate) head(it) else full(it)}""") }
            "getArtists" -> Canned.artists
            "updatePlaylist" -> {
                val list = lists.firstOrNull { it.id == param("playlistId") }
                when {
                    list == null -> Canned.notFound
                    (list.owner ?: "owner") != user -> Canned.failed(50, "not the owner")
                    else -> {
                        all("songIndexToRemove").map { it.toInt() }.sortedDescending().forEach { list.songs.removeAt(it) }
                        list.songs += all("songIdToAdd")
                        ok("")
                    }
                }
            }
            "star" -> ok("").also { starred += param("id")!! }
            "unstar" -> ok("").also { starred -= param("id")!! }
            else -> Canned.failed(0, "unknown call")
        }
        return MockResponse().setBody(body).setHeader("Content-Type", "application/json")
    }

    private fun head(list: ServerList): String {
        val owner = list.owner?.let { ""","owner":"$it"""" }.orEmpty()
        return """{"id":"${list.id}","name":"${list.name}"$owner,"public":true,"songCount":${list.songs.size}}"""
    }

    private fun full(list: ServerList) = head(list).dropLast(1) + ""","entry":[${list.songs.joinToString(",") { """{"id":"$it","title":"t$it"}""" }}]}"""

    private fun ok(body: String) = """{"subsonic-response":{"status":"ok","version":"1.16.1","openSubsonic":true$body}}"""
}
