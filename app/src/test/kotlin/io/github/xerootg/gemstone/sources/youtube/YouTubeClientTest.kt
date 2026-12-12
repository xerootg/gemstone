package io.github.xerootg.gemstone.sources.youtube

import io.github.xerootg.gemstone.sources.ytmusic.YtSession
import io.github.xerootg.gemstone.sources.ytmusic.YtSessionHolder
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class YouTubeClientTest {
    private lateinit var server: MockWebServer
    private val http = OkHttpClient.Builder().callTimeout(5, TimeUnit.SECONDS).build()
    private var now = 1_700_000_000_000L

    private class FakeHolder(var current: YtSession?) : YtSessionHolder {
        override var generation = 1
        var rejections = 0
        override suspend fun session(): YtSession? = current
        override fun rejected(session: YtSession) {
            if (current === session) {
                current = null
                generation++
                rejections++
            }
        }
        override fun heard(answer: JsonObject, generation: Int) {}
    }

    private val session = YtSession(mapOf("SAPISID" to "secret-sapisid", "SID" to "secret-sid"), "Owner")

    private val subsJson = """
        {
          "contents": {
            "twoColumnBrowseResultsRenderer": {
              "tabs": [{
                "tabRenderer": {
                  "selected": true,
                  "content": {
                    "richGridRenderer": {
                      "contents": [{
                        "richItemRenderer": {
                          "content": {
                            "videoRenderer": {
                              "videoId": "abc123",
                              "title": {"simpleText": "Signed Feed Video"},
                              "ownerText": {"simpleText": "Creator"}
                            }
                          }
                        }
                      }]
                    }
                  }
                }
              }]
            }
          }
        }
    """.trimIndent()

    private val searchJson = """
        {
          "contents": {
            "twoColumnSearchResultsRenderer": {
              "primaryContents": {
                "sectionListRenderer": {
                  "contents": [{
                    "itemSectionRenderer": {
                      "contents": [{
                        "videoRenderer": {
                          "videoId": "srch1",
                          "title": {"simpleText": "Search Hit"},
                          "ownerText": {"simpleText": "Uploader"}
                        }
                      }]
                    }
                  }]
                }
              }
            }
          }
        }
    """.trimIndent()

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun signedSubscriptionsCarryWwwOriginSignatureAndAnonymousSearchCarriesNoCookies() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(200).setBody(subsJson))
        server.enqueue(MockResponse().setResponseCode(200).setBody(searchJson))
        val holder = FakeHolder(session)
        val client = YouTubeClient(
            http = http,
            base = server.url("/youtubei/v1/"),
            locale = Locale.US,
            holder = holder,
            signs = { true },
            clock = { now },
        )

        val subs = client.subscriptions(read = YouTubeParser::subscriptions)
        assertEquals(listOf("abc123"), subs.items.map { it.videoId })
        val subsReq = server.takeRequest()
        assertEquals(session.cookieHeader, subsReq.getHeader("Cookie"))
        assertEquals(session.authorization(now / 1000, YouTubeInterface.ORIGIN), subsReq.getHeader("Authorization"))
        assertEquals(YouTubeInterface.CLIENT_ID, subsReq.getHeader(YouTubeInterface.HEADER_CLIENT_NAME))
        assertEquals(YouTubeInterface.ORIGIN, subsReq.getHeader("Origin"))
        assertTrue(subsReq.body.readUtf8().contains("\"browseId\":\"FEsubscriptions\""))

        val search = client.search("zune", read = YouTubeParser::search)
        assertEquals(listOf("srch1"), search.items.map { it.videoId })
        val searchReq = server.takeRequest()
        assertNull(searchReq.getHeader("Cookie"))
        assertNull(searchReq.getHeader("Authorization"))
        assertTrue(searchReq.body.readUtf8().contains("\"query\":\"zune\""))
    }

    @Test
    fun signedRecommendedPlaylistsAndPlaylistVideosSendBrowseIdsAndRejectInvalidPlaylistId() = runBlocking {
        val playlistsJson = """
            {
              "contents": {
                "twoColumnBrowseResultsRenderer": {
                  "tabs": [{
                    "tabRenderer": {
                      "selected": true,
                      "content": {
                        "richGridRenderer": {
                          "contents": [{
                            "richItemRenderer": {
                              "content": {
                                "playlistRenderer": {
                                  "playlistId": "PL_abc-123",
                                  "title": {"simpleText": "Saved"},
                                  "videoCountText": {"simpleText": "3 videos"}
                                }
                              }
                            }
                          }]
                        }
                      }
                    }
                  }]
                }
              }
            }
        """.trimIndent()
        val playlistVideosJson = """
            {
              "contents": {
                "twoColumnBrowseResultsRenderer": {
                  "tabs": [{
                    "tabRenderer": {
                      "selected": true,
                      "content": {
                        "sectionListRenderer": {
                          "contents": [{
                            "itemSectionRenderer": {
                              "contents": [{
                                "playlistVideoListRenderer": {
                                  "contents": [{
                                    "playlistVideoRenderer": {
                                      "videoId": "pv1",
                                      "isPlayable": true,
                                      "title": {"simpleText": "In Playlist"},
                                      "shortBylineText": {"simpleText": "Creator"}
                                    }
                                  }]
                                }
                              }]
                            }
                          }]
                        }
                      }
                    }
                  }]
                }
              }
            }
        """.trimIndent()

        server.enqueue(MockResponse().setResponseCode(200).setBody(subsJson))
        server.enqueue(MockResponse().setResponseCode(200).setBody(playlistsJson))
        server.enqueue(MockResponse().setResponseCode(200).setBody(playlistVideosJson))
        server.enqueue(MockResponse().setResponseCode(200).setBody(subsJson))
        server.enqueue(MockResponse().setResponseCode(200).setBody(playlistsJson))
        server.enqueue(MockResponse().setResponseCode(200).setBody(playlistVideosJson))
        val holder = FakeHolder(session)
        val client = YouTubeClient(
            http = http,
            base = server.url("/youtubei/v1/"),
            locale = Locale.US,
            holder = holder,
            signs = { true },
            clock = { now },
        )

        val rec = client.recommended(read = YouTubeParser::recommended)
        assertEquals(listOf("abc123"), rec.items.map { it.videoId })
        val recReq = server.takeRequest()
        assertEquals(session.cookieHeader, recReq.getHeader("Cookie"))
        assertEquals(session.authorization(now / 1000, YouTubeInterface.ORIGIN), recReq.getHeader("Authorization"))
        assertTrue(recReq.body.readUtf8().contains("\"browseId\":\"FEwhat_to_watch\""))

        val lists = client.playlists(read = YouTubeParser::playlists)
        assertEquals(listOf("PL_abc-123"), lists.items.map { it.playlistId })
        val listsReq = server.takeRequest()
        assertEquals(session.cookieHeader, listsReq.getHeader("Cookie"))
        assertEquals(session.authorization(now / 1000, YouTubeInterface.ORIGIN), listsReq.getHeader("Authorization"))
        assertTrue(listsReq.body.readUtf8().contains("\"browseId\":\"FEplaylist_aggregation\""))

        val videos = client.playlistVideos("PL_abc-123", read = YouTubeParser::playlistVideos)
        assertEquals(listOf("pv1"), videos.items.map { it.videoId })
        val videosReq = server.takeRequest()
        assertEquals(session.cookieHeader, videosReq.getHeader("Cookie"))
        assertEquals(session.authorization(now / 1000, YouTubeInterface.ORIGIN), videosReq.getHeader("Authorization"))
        assertTrue(videosReq.body.readUtf8().contains("\"browseId\":\"VLPL_abc-123\""))

        // Continuation calls send "continuation" instead of "browseId".
        client.recommended(token = "REC_TOK", read = YouTubeParser::recommended)
        val recContBody = server.takeRequest().body.readUtf8()
        assertTrue(recContBody.contains("\"continuation\":\"REC_TOK\"") && !recContBody.contains("\"browseId\""))

        client.playlists(token = "PL_TOK", read = YouTubeParser::playlists)
        val plContBody = server.takeRequest().body.readUtf8()
        assertTrue(plContBody.contains("\"continuation\":\"PL_TOK\"") && !plContBody.contains("\"browseId\""))

        client.playlistVideos("PL_abc-123", token = "PV_TOK", read = YouTubeParser::playlistVideos)
        val pvContBody = server.takeRequest().body.readUtf8()
        assertTrue(pvContBody.contains("\"continuation\":\"PV_TOK\"") && !pvContBody.contains("\"browseId\""))

        var kind: YouTubeException.Kind? = null
        try {
            client.playlistVideos("../bad", read = YouTubeParser::playlistVideos)
        } catch (e: YouTubeException) {
            kind = e.kind
        }
        assertEquals(YouTubeException.Kind.Changed, kind)
        assertEquals(6, server.requestCount)
    }

    @Test
    fun signedCallsDoNotFollowRedirects() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "https://other.example/steal"))
        val holder = FakeHolder(session)
        val client = YouTubeClient(http, server.url("/youtubei/v1/"), Locale.US, holder = holder, signs = { true }, clock = { now })

        var kind: YouTubeException.Kind? = null
        try {
            client.subscriptions(read = YouTubeParser::subscriptions)
        } catch (e: YouTubeException) {
            kind = e.kind
        }
        assertEquals(YouTubeException.Kind.Refused, kind)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun unauthorizedOrLoggedOutResponseDropsSession() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(401))
        val holder = FakeHolder(session)
        val client = YouTubeClient(http, server.url("/youtubei/v1/"), Locale.US, holder = holder, signs = { true }, clock = { now })

        var kind: YouTubeException.Kind? = null
        try {
            client.subscriptions(read = YouTubeParser::subscriptions)
        } catch (e: YouTubeException) {
            kind = e.kind
        }
        assertEquals(YouTubeException.Kind.SignedOut, kind)
        assertEquals(1, holder.rejections)
        assertNull(holder.current)

        // Logged-out payload on HTTP 200 drops session too.
        holder.current = session
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"responseContext":{"mainAppWebResponseContext":{"loggedOut":true}}}"""))
        kind = null
        try {
            client.channels(read = YouTubeParser::channels)
        } catch (e: YouTubeException) {
            kind = e.kind
        }
        assertEquals(YouTubeException.Kind.SignedOut, kind)
        assertEquals(2, holder.rejections)
    }

    @Test
    fun cachesResponsesRefreshesWhenFreshEvictsParseErrorsAndStopsWhenDisabled() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(200).setBody(searchJson))
        server.enqueue(MockResponse().setResponseCode(200).setBody(searchJson))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"broken":true}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody(searchJson))
        val enabled = AtomicBoolean(true)
        val client = YouTubeClient(http, server.url("/youtubei/v1/"), Locale.US, enabled = enabled::get, clock = { now })

        // First call caches; second hits cache (still 1 server request).
        assertEquals(1, client.search("metro", read = YouTubeParser::search).items.size)
        assertEquals(1, client.search("metro", read = YouTubeParser::search).items.size)
        assertEquals(1, server.requestCount)

        // Fresh search bypasses cache.
        assertEquals(1, client.search("metro", fresh = true, read = YouTubeParser::search).items.size)
        assertEquals(2, server.requestCount)

        // Parse failure evicts the cached entry so a retry asks the server again.
        var threwChanged = false
        try {
            client.search("bad", read = YouTubeParser::search)
        } catch (e: YouTubeException) {
            threwChanged = e.kind == YouTubeException.Kind.Changed
        }
        assertTrue(threwChanged)
        assertEquals(1, client.search("bad", read = YouTubeParser::search).items.size)
        assertEquals(4, server.requestCount)

        // Switched off refuses even a previously cached query and makes zero network requests.
        enabled.set(false)
        var kind: YouTubeException.Kind? = null
        try {
            client.search("metro", read = YouTubeParser::search)
        } catch (e: YouTubeException) {
            kind = e.kind
        }
        assertEquals(YouTubeException.Kind.Unreachable, kind)
        assertEquals(4, server.requestCount)
    }
}
