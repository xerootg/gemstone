package io.github.xerootg.gemstone.sources.youtube

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YouTubeParserTest {
    private val json = Json { ignoreUnknownKeys = true }

    private fun obj(raw: String) = json.parseToJsonElement(raw).jsonObject

    @Test
    fun subscriptionsReadsRichGridLockupsSkipsShortsAndReadsContinuation() {
        val answer = obj(
            """
            {
              "contents": {
                "twoColumnBrowseResultsRenderer": {
                  "tabs": [{
                    "tabRenderer": {
                      "selected": true,
                      "content": {
                        "richGridRenderer": {
                          "contents": [
                            {
                              "richItemRenderer": {
                                "content": {
                                  "videoRenderer": {
                                    "videoId": "vid_1",
                                    "title": {"runs": [{"text": "First Video"}]},
                                    "ownerText": {"runs": [{"text": "Alpha Channel", "navigationEndpoint": {"browseEndpoint": {"browseId": "UCalpha"}}}]},
                                    "lengthText": {"simpleText": "12:34"},
                                    "publishedTimeText": {"simpleText": "2 hours ago"},
                                    "shortViewCountText": {"simpleText": "14K views"},
                                    "thumbnail": {"thumbnails": [
                                      {"url": "https://i.ytimg.com/vi/vid_1/hqdefault.jpg"},
                                      {"url": "https://i.ytimg.com/vi/vid_1/maxresdefault.jpg"}
                                    ]}
                                  }
                                }
                              }
                            },
                            {
                              "richSectionRenderer": {
                                "content": {
                                  "richShelfRenderer": {
                                    "title": {"runs": [{"text": "Shorts"}]},
                                    "contents": [{"richItemRenderer": {"content": {"shortsLockupViewModel": {"entityId": "short_1"}}}}]
                                  }
                                }
                              }
                            },
                            {
                              "richItemRenderer": {
                                "content": {
                                  "lockupViewModel": {
                                    "contentType": "LOCKUP_CONTENT_TYPE_VIDEO",
                                    "contentId": "vid_2",
                                    "contentImage": {
                                      "thumbnailViewModel": {
                                        "image": {"sources": [{"url": "https://i.ytimg.com/vi/vid_2/hq720.jpg"}]},
                                        "overlays": [{
                                          "thumbnailOverlayBadgeViewModel": {
                                            "thumbnailBadges": [{"thumbnailBadgeViewModel": {"text": "8:05"}}]
                                          }
                                        }]
                                      }
                                    },
                                    "metadata": {
                                      "lockupMetadataViewModel": {
                                        "title": {"content": "Second Lockup Video"},
                                        "image": {
                                          "decoratedAvatarViewModel": {
                                            "rendererContext": {
                                              "commandContext": {
                                                "onTap": {"innertubeCommand": {"browseEndpoint": {"browseId": "UCbeta"}}}
                                              }
                                            }
                                          }
                                        },
                                        "metadata": {
                                          "contentMetadataViewModel": {
                                            "metadataRows": [
                                              {"metadataParts": [{"text": {"content": "Beta Channel"}}]},
                                              {"metadataParts": [{"text": {"content": "5.2K views"}}, {"text": {"content": "1 day ago"}}]}
                                            ]
                                          }
                                        }
                                      }
                                    }
                                  }
                                }
                              }
                            },
                            {
                              "continuationItemRenderer": {
                                "continuationEndpoint": {
                                  "continuationCommand": {"token": "NEXT_SUBS_TOKEN"}
                                }
                              }
                            }
                          ]
                        }
                      }
                    }
                  }]
                }
              }
            }
            """.trimIndent(),
        )

        val page = YouTubeParser.subscriptions(answer)
        assertEquals(2, page.items.size)
        assertEquals("NEXT_SUBS_TOKEN", page.continuation)

        val first = page.items[0]
        assertEquals("vid_1", first.videoId)
        assertEquals("First Video", first.title)
        assertEquals("Alpha Channel", first.channelName)
        assertEquals("UCalpha", first.channelId)
        assertEquals("12:34", first.durationText)
        assertEquals("2 hours ago", first.publishedText)
        assertEquals("https://i.ytimg.com/vi/vid_1/maxresdefault.jpg", first.thumbnailUrl)
        assertEquals("Alpha Channel · 12:34 · 2 hours ago", first.feedDetail)

        val second = page.items[1]
        assertEquals("vid_2", second.videoId)
        assertEquals("Second Lockup Video", second.title)
        assertEquals("Beta Channel", second.channelName)
        assertEquals("UCbeta", second.channelId)
        assertEquals("8:05", second.durationText)
        assertEquals("1 day ago", second.publishedText)
        assertEquals("5.2K views", second.viewsText)
        assertEquals("https://i.ytimg.com/vi/vid_2/hq720.jpg", second.thumbnailUrl)
    }

    @Test
    fun subscriptionsContinuationAppendsItemsAndDedupes() {
        val answer = obj(
            """
            {
              "onResponseReceivedActions": [{
                "appendContinuationItemsAction": {
                  "continuationItems": [
                    {"richItemRenderer": {"content": {"videoRenderer": {"videoId": "vid_3", "title": {"simpleText": "Third"}, "ownerText": {"simpleText": "Gamma"}}}}},
                    {"richItemRenderer": {"content": {"videoRenderer": {"videoId": "vid_3", "title": {"simpleText": "Duplicate"}, "ownerText": {"simpleText": "Gamma"}}}}}
                  ]
                }
              }]
            }
            """.trimIndent(),
        )
        val page = YouTubeParser.subscriptions(answer)
        assertEquals(listOf("vid_3"), page.items.map { it.videoId })
        assertNull(page.continuation)
    }

    @Test
    fun channelsParsesSubscriptionListNormalizesThumbnailsAndSplitsHandleFromSubscribers() {
        val answer = obj(
            """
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
                                "shelfRenderer": {
                                  "content": {
                                    "expandedShelfContentsRenderer": {
                                      "items": [
                                        {
                                          "channelRenderer": {
                                            "channelId": "UCone",
                                            "title": {"simpleText": "Channel One"},
                                            "subscriberCountText": {"simpleText": "@channelone"},
                                            "videoCountText": {"simpleText": "420K subscribers"},
                                            "thumbnail": {"thumbnails": [{"url": "//yt3.googleusercontent.com/avatar1=s176"}]}
                                          }
                                        },
                                        {
                                          "gridChannelRenderer": {
                                            "channelId": "UCtwo",
                                            "title": {"simpleText": "Channel Two"},
                                            "subscriberCountText": {"simpleText": "12K subscribers"},
                                            "thumbnail": {"thumbnails": [{"url": "https://yt3.googleusercontent.com/avatar2=s176"}]}
                                          }
                                        }
                                      ]
                                    }
                                  }
                                }
                              }]
                            }
                          }, {
                            "continuationItemRenderer": {
                              "continuationEndpoint": {"continuationCommand": {"token": "MORE_CHANNELS"}}
                            }
                          }]
                        }
                      }
                    }
                  }]
                }
              }
            }
            """.trimIndent(),
        )

        val page = YouTubeParser.channels(answer)
        assertEquals(2, page.items.size)
        assertEquals("MORE_CHANNELS", page.continuation)
        assertEquals("UCone", page.items[0].channelId)
        assertEquals("@channelone", page.items[0].handle)
        assertEquals("420K subscribers", page.items[0].detail)
        assertEquals("@channelone · 420K subscribers", page.items[0].line)
        assertEquals("https://yt3.googleusercontent.com/avatar1=s176", page.items[0].thumbnailUrl)
        assertEquals("12K subscribers", page.items[1].line)
    }

    @Test
    fun channelVideosFallsBackToChannelIdentityWhenOwnerOmitted() {
        val channel = YouTubeChannel("UCxyz", "Tech Talk", "@techtalk", "50K subscribers", null)
        val answer = obj(
            """
            {
              "contents": {
                "twoColumnBrowseResultsRenderer": {
                  "tabs": [
                    {"tabRenderer": {"selected": false}},
                    {
                      "tabRenderer": {
                        "selected": true,
                        "content": {
                          "richGridRenderer": {
                            "contents": [{
                              "richItemRenderer": {
                                "content": {
                                  "videoRenderer": {
                                    "videoId": "ch_vid_1",
                                    "title": {"runs": [{"text": "Deep Dive"}]},
                                    "lengthText": {"simpleText": "24:10"},
                                    "publishedTimeText": {"simpleText": "3 days ago"},
                                    "shortViewCountText": {"simpleText": "8.1K views"}
                                  }
                                }
                              }
                            }]
                          }
                        }
                      }
                    }
                  ]
                }
              }
            }
            """.trimIndent(),
        )

        val page = YouTubeParser.channelVideos(answer, channel)
        val video = page.items.single()
        assertEquals("Tech Talk", video.channelName)
        assertEquals("UCxyz", video.channelId)
        assertEquals("24:10 · 3 days ago · 8.1K views", video.channelDetail)
    }

    @Test
    fun searchSkipsAdsAndReelsAndReadsCommandsContinuation() {
        val initial = obj(
            """
            {
              "contents": {
                "twoColumnSearchResultsRenderer": {
                  "primaryContents": {
                    "sectionListRenderer": {
                      "contents": [
                        {
                          "itemSectionRenderer": {
                            "contents": [
                              {"adSlotRenderer": {}},
                              {"reelShelfRenderer": {}},
                              {
                                "videoRenderer": {
                                  "videoId": "s_1",
                                  "title": {"runs": [{"text": "Zune HD Review"}]},
                                  "ownerText": {"runs": [{"text": "Retro Tech", "navigationEndpoint": {"browseEndpoint": {"browseId": "UCretro"}}}]},
                                  "badges": [{"metadataBadgeRenderer": {"style": "BADGE_STYLE_TYPE_LIVE_NOW", "label": "LIVE"}}],
                                  "thumbnail": {"thumbnails": [{"url": "https://i.ytimg.com/vi/s_1/hqdefault.jpg"}]}
                                }
                              }
                            ]
                          }
                        },
                        {
                          "continuationItemRenderer": {
                            "continuationEndpoint": {"continuationCommand": {"token": "SEARCH_NEXT"}}
                          }
                        }
                      ]
                    }
                  }
                }
              }
            }
            """.trimIndent(),
        )
        val firstPage = YouTubeParser.search(initial)
        assertEquals(1, firstPage.items.size)
        assertEquals("LIVE", firstPage.items[0].durationText)
        assertEquals("SEARCH_NEXT", firstPage.continuation)

        val next = obj(
            """
            {
              "onResponseReceivedCommands": [{
                "appendContinuationItemsAction": {
                  "continuationItems": [{
                    "itemSectionRenderer": {
                      "contents": [{
                        "videoRenderer": {
                          "videoId": "s_2",
                          "title": {"runs": [{"text": "Metro UI History"}]},
                          "ownerText": {"simpleText": "Design Archive"}
                        }
                      }]
                    }
                  }]
                }
              }]
            }
            """.trimIndent(),
        )
        val secondPage = YouTubeParser.search(next)
        assertEquals(listOf("s_2"), secondPage.items.map { it.videoId })
    }

    @Test
    fun unrecognisedResponseThrowsChangedWhileEmptyMessageReturnsEmpty() {
        var threwChanged = false
        try {
            YouTubeParser.subscriptions(obj("""{"unexpected": {}}"""))
        } catch (e: YouTubeException) {
            threwChanged = e.kind == YouTubeException.Kind.Changed
        }
        assertTrue(threwChanged)

        val emptyFeed = obj(
            """
            {
              "contents": {
                "twoColumnBrowseResultsRenderer": {
                  "tabs": [{
                    "tabRenderer": {
                      "selected": true,
                      "content": {
                        "sectionListRenderer": {
                          "contents": [{"backgroundPromoRenderer": {}}]
                        }
                      }
                    }
                  }]
                }
              }
            }
            """.trimIndent(),
        )
        val page = YouTubeParser.subscriptions(emptyFeed)
        assertTrue(page.items.isEmpty())
        assertNull(page.continuation)

        // Renamed renderer inside a valid richGridRenderer must fail with Changed, not look empty.
        var threwForBrokenLeaf = false
        try {
            YouTubeParser.subscriptions(
                obj(
                    """
                    {
                      "contents": {
                        "twoColumnBrowseResultsRenderer": {
                          "tabs": [{
                            "tabRenderer": {
                              "selected": true,
                              "content": {
                                "richGridRenderer": {
                                  "contents": [
                                    {"richItemRenderer": {"content": {"videoRenderer": {"renamedId": "x"}}}}
                                  ]
                                }
                              }
                            }
                          }]
                        }
                      }
                    }
                    """.trimIndent(),
                ),
            )
        } catch (e: YouTubeException) {
            threwForBrokenLeaf = e.kind == YouTubeException.Kind.Changed
        }
        assertTrue(threwForBrokenLeaf)

        // Header reload command preceding appendContinuationItemsAction must not mask feed items.
        val mixedContinuation = obj(
            """
            {
              "onResponseReceivedActions": [
                {"reloadContinuationItemsCommand": {"slot": "RELOAD_CONTINUATION_SLOT_HEADER", "continuationItems": []}},
                {"appendContinuationItemsAction": {"continuationItems": [
                  {"richItemRenderer": {"content": {"videoRenderer": {"videoId": "after_hdr", "title": {"simpleText": "After Header"}, "ownerText": {"simpleText": "Chan"}}}}}
                ]}}
              ]
            }
            """.trimIndent(),
        )
        assertEquals(listOf("after_hdr"), YouTubeParser.subscriptions(mixedContinuation).items.map { it.videoId })
    }

    @Test
    fun interfaceValidatesHostsAndVideoAndChannelUrls() {
        assertTrue(YouTubeInterface.signable("https://www.youtube.com/youtubei/v1/browse".toHttpUrl()))
        assertFalse(YouTubeInterface.signable("http://www.youtube.com/youtubei/v1/browse".toHttpUrl()))
        assertFalse(YouTubeInterface.signable("https://evil.example/youtubei/v1/browse".toHttpUrl()))
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", YouTubeInterface.watchUrl("dQw4w9WgXcQ"))
        assertNull(YouTubeInterface.watchUrl("bad/id?x=1"))
        assertEquals("https://www.youtube.com/channel/UC_x5XG1OV2P6uZZ5FSM9Ttw", YouTubeInterface.channelUrl("UC_x5XG1OV2P6uZZ5FSM9Ttw"))
        assertNull(YouTubeInterface.channelUrl("../etc"))
    }
}
