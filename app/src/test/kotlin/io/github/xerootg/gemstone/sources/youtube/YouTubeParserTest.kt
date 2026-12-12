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
    fun recommendedSkipsHomeAdsAndNonVideoLockupsAndReadsVideosAndContinuation() {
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
                            {"richItemRenderer": {"content": {"displayAdRenderer": {}}}},
                            {"richItemRenderer": {"content": {"inFeedAdLayoutRenderer": {}}}},
                            {"richSectionRenderer": {"content": {"statementBannerRenderer": {}}}},
                            {
                              "richItemRenderer": {
                                "content": {
                                  "lockupViewModel": {
                                    "contentType": "LOCKUP_CONTENT_TYPE_PLAYLIST",
                                    "contentId": "RDmix123",
                                    "metadata": {"lockupMetadataViewModel": {"title": {"content": "My Mix"}}}
                                  }
                                }
                              }
                            },
                            {
                              "richItemRenderer": {
                                "content": {
                                  "lockupViewModel": {
                                    "contentType": "LOCKUP_CONTENT_TYPE_VIDEO",
                                    "contentId": "rec_1",
                                    "contentImage": {
                                      "thumbnailViewModel": {
                                        "image": {"sources": [{"url": "https://i.ytimg.com/vi/rec_1/hq720.jpg"}]},
                                        "overlays": [{
                                          "thumbnailOverlayBadgeViewModel": {
                                            "thumbnailBadges": [{"thumbnailBadgeViewModel": {"text": "15:20"}}]
                                          }
                                        }]
                                      }
                                    },
                                    "metadata": {
                                      "lockupMetadataViewModel": {
                                        "title": {"content": "Recommended Clip"},
                                        "metadata": {
                                          "contentMetadataViewModel": {
                                            "metadataRows": [
                                              {"metadataParts": [{"text": {"content": "Curator"}}]},
                                              {"metadataParts": [{"text": {"content": "90K views"}}, {"text": {"content": "4 days ago"}}]}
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
                                "continuationEndpoint": {"continuationCommand": {"token": "REC_NEXT"}}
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

        val page = YouTubeParser.recommended(answer)
        assertEquals(1, page.items.size)
        assertEquals("REC_NEXT", page.continuation)
        assertEquals("rec_1", page.items[0].videoId)
        assertEquals("Recommended Clip", page.items[0].title)
        assertEquals("Curator", page.items[0].channelName)
        assertEquals("15:20", page.items[0].durationText)
        assertEquals("4 days ago", page.items[0].publishedText)

        // Home feed empty nudge returns empty without throwing Changed.
        val nudge = obj(
            """
            {
              "contents": {
                "twoColumnBrowseResultsRenderer": {
                  "tabs": [{
                    "tabRenderer": {
                      "selected": true,
                      "content": {
                        "richGridRenderer": {
                          "contents": [{"richSectionRenderer": {"content": {"feedNudgeRenderer": {}}}}]
                        }
                      }
                    }
                  }]
                }
              }
            }
            """.trimIndent(),
        )
        assertTrue(YouTubeParser.recommended(nudge).items.isEmpty())

        // A skipped ad alongside a broken video leaf must still throw Changed.
        var threwWithSkippedAd = false
        try {
            YouTubeParser.recommended(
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
                                    {"richItemRenderer": {"content": {"displayAdRenderer": {}}}},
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
            threwWithSkippedAd = e.kind == YouTubeException.Kind.Changed
        }
        assertTrue(threwWithSkippedAd)
    }

    @Test
    fun playlistsReadsLockupGridAndClassicRenderersAndDetectsBrokenLeaves() {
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
                                  "lockupViewModel": {
                                    "contentType": "LOCKUP_CONTENT_TYPE_PLAYLIST",
                                    "contentId": "VLPL_lockup_1",
                                    "contentImage": {
                                      "collectionThumbnailViewModel": {
                                        "primaryThumbnail": {
                                          "thumbnailViewModel": {
                                            "image": {"sources": [{"url": "//i.ytimg.com/vi/p1/hqdefault.jpg"}]},
                                            "overlays": [{
                                              "thumbnailOverlayBadgeViewModel": {
                                                "thumbnailBadges": [{"thumbnailBadgeViewModel": {"text": "18 videos"}}]
                                              }
                                            }]
                                          }
                                        }
                                      }
                                    },
                                    "metadata": {
                                      "lockupMetadataViewModel": {
                                        "title": {"content": "Hardware Teardowns"},
                                        "metadata": {
                                          "contentMetadataViewModel": {
                                            "metadataRows": [
                                              {"metadataParts": [{"text": {"content": "Retro Video Club"}}, {"text": {"content": "Playlist"}}]},
                                              {"metadataParts": [{"text": {"content": "View full playlist"}}]}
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
                              "richItemRenderer": {
                                "content": {
                                  "lockupViewModel": {
                                    "contentType": "LOCKUP_CONTENT_TYPE_VIDEO",
                                    "contentId": "not_a_playlist"
                                  }
                                }
                              }
                            },
                            {
                              "richItemRenderer": {
                                "content": {
                                  "gridPlaylistRenderer": {
                                    "playlistId": "PL_grid_2",
                                    "title": {"runs": [{"text": "Saved Talks"}]},
                                    "shortBylineText": {"simpleText": "Conf Archive"},
                                    "videoCountText": {"simpleText": "7 videos"},
                                    "thumbnail": {"thumbnails": [{"url": "https://i.ytimg.com/vi/p2/hqdefault.jpg"}]}
                                  }
                                }
                              }
                            },
                            {
                              "richItemRenderer": {
                                "content": {
                                  "playlistRenderer": {
                                    "navigationEndpoint": {"browseEndpoint": {"browseId": "VLWL"}},
                                    "title": {"simpleText": "Watch later"},
                                    "videoCountShortText": {"simpleText": "42 videos"}
                                  }
                                }
                              }
                            },
                            {
                              "continuationItemRenderer": {
                                "continuationEndpoint": {"continuationCommand": {"token": "PL_NEXT"}}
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

        val page = YouTubeParser.playlists(answer)
        assertEquals(3, page.items.size)
        assertEquals("PL_NEXT", page.continuation)

        assertEquals("PL_lockup_1", page.items[0].playlistId)
        assertEquals("Hardware Teardowns", page.items[0].title)
        assertEquals("Retro Video Club", page.items[0].author)
        assertEquals("18 videos", page.items[0].countText)
        assertEquals("18 videos · Retro Video Club", page.items[0].line)
        assertEquals("https://i.ytimg.com/vi/p1/hqdefault.jpg", page.items[0].thumbnailUrl)

        assertEquals("PL_grid_2", page.items[1].playlistId)
        assertEquals("7 videos · Conf Archive", page.items[1].line)

        assertEquals("WL", page.items[2].playlistId)
        assertEquals("Watch later", page.items[2].title)
        assertEquals("42 videos", page.items[2].line)

        // Playlists continuation via appendContinuationItemsAction.
        val cont = obj(
            """
            {
              "onResponseReceivedActions": [{
                "appendContinuationItemsAction": {
                  "continuationItems": [{
                    "richItemRenderer": {
                      "content": {
                        "playlistRenderer": {
                          "playlistId": "PL_more",
                          "title": {"simpleText": "More Saved"}
                        }
                      }
                    }
                  }]
                }
              }]
            }
            """.trimIndent(),
        )
        assertEquals(listOf("PL_more"), YouTubeParser.playlists(cont).items.map { it.playlistId })

        // Empty playlists message returns empty rather than Changed.
        val emptyLists = obj(
            """
            {
              "contents": {
                "twoColumnBrowseResultsRenderer": {
                  "tabs": [{
                    "tabRenderer": {
                      "selected": true,
                      "content": {
                        "sectionListRenderer": {
                          "contents": [{"messageRenderer": {}}]
                        }
                      }
                    }
                  }]
                }
              }
            }
            """.trimIndent(),
        )
        assertTrue(YouTubeParser.playlists(emptyLists).items.isEmpty())

        // Non-VL browseId on a playlistRenderer must not be accepted as a playlist id.
        var threwForNonVl = false
        try {
            YouTubeParser.playlists(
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
                                  "contents": [{
                                    "richItemRenderer": {
                                      "content": {
                                        "playlistRenderer": {
                                          "navigationEndpoint": {"browseEndpoint": {"browseId": "UCchannelNotPlaylist"}},
                                          "title": {"simpleText": "Not a playlist"}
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
                    """.trimIndent(),
                ),
            )
        } catch (e: YouTubeException) {
            threwForNonVl = e.kind == YouTubeException.Kind.Changed
        }
        assertTrue(threwForNonVl)

        var threwChanged = false
        try {
            YouTubeParser.playlists(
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
                                    {"richItemRenderer": {"content": {"playlistRenderer": {"renamedId": "x"}}}}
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
            threwChanged = e.kind == YouTubeException.Kind.Changed
        }
        assertTrue(threwChanged)
    }

    @Test
    fun playlistVideosReadsEntriesSkipsUnplayableHandlesEmptyAndDetectsBrokenLeaves() {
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
                                "playlistVideoListRenderer": {
                                  "contents": [
                                    {
                                      "playlistVideoRenderer": {
                                        "videoId": "pv_1",
                                        "isPlayable": true,
                                        "title": {"runs": [{"text": "Saved Video One"}]},
                                        "shortBylineText": {"runs": [{"text": "Maker Lab", "navigationEndpoint": {"browseEndpoint": {"browseId": "UCmaker"}}}]},
                                        "lengthText": {"simpleText": "19:45"},
                                        "videoInfo": {"runs": [{"text": "25K views"}, {"text": " • "}, {"text": "3 weeks ago"}]},
                                        "thumbnail": {"thumbnails": [{"url": "https://i.ytimg.com/vi/pv_1/hqdefault.jpg"}]}
                                      }
                                    },
                                    {
                                      "playlistVideoRenderer": {
                                        "videoId": "pv_deleted",
                                        "isPlayable": false,
                                        "title": {"runs": [{"text": "[Private video]"}]}
                                      }
                                    },
                                    {
                                      "playlistVideoRenderer": {
                                        "videoId": "pv_proto3_deleted",
                                        "title": {"runs": [{"text": "[Deleted video]"}]}
                                      }
                                    },
                                    {
                                      "continuationItemRenderer": {
                                        "continuationEndpoint": {"continuationCommand": {"token": "PV_NEXT"}}
                                      }
                                    }
                                  ]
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
            """.trimIndent(),
        )

        val page = YouTubeParser.playlistVideos(answer)
        assertEquals(1, page.items.size)
        assertEquals("PV_NEXT", page.continuation)
        val first = page.items[0]
        assertEquals("pv_1", first.videoId)
        assertEquals("Saved Video One", first.title)
        assertEquals("Maker Lab", first.channelName)
        assertEquals("UCmaker", first.channelId)
        assertEquals("19:45", first.durationText)
        assertEquals("25K views", first.viewsText)
        assertEquals("3 weeks ago", first.publishedText)

        // An empty playlist returns an empty page rather than failing with Changed.
        val emptyPlaylist = obj(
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
                              "contents": [{"playlistVideoListRenderer": {"contents": []}}]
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
        val emptyPage = YouTubeParser.playlistVideos(emptyPlaylist)
        assertTrue(emptyPage.items.isEmpty())
        assertNull(emptyPage.continuation)

        // Playlist videos continuation via appendContinuationItemsAction.
        val cont = obj(
            """
            {
              "onResponseReceivedActions": [{
                "appendContinuationItemsAction": {
                  "continuationItems": [{
                    "playlistVideoRenderer": {
                      "videoId": "pv_2",
                      "isPlayable": true,
                      "title": {"simpleText": "Next Playlist Video"},
                      "shortBylineText": {"simpleText": "Maker Lab"}
                    }
                  }]
                }
              }]
            }
            """.trimIndent(),
        )
        assertEquals(listOf("pv_2"), YouTubeParser.playlistVideos(cont).items.map { it.videoId })

        // Broken leaf inside playlistVideoListRenderer throws Changed even alongside an unplayable entry.
        var threwChanged = false
        try {
            YouTubeParser.playlistVideos(
                obj(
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
                                        "playlistVideoListRenderer": {
                                          "contents": [
                                            {"playlistVideoRenderer": {"videoId": "pv_gone", "title": {"simpleText": "[Deleted video]"}}},
                                            {"playlistVideoRenderer": {"renamedId": "x"}}
                                          ]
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
                    """.trimIndent(),
                ),
            )
        } catch (e: YouTubeException) {
            threwChanged = e.kind == YouTubeException.Kind.Changed
        }
        assertTrue(threwChanged)
    }

    @Test
    fun interfaceValidatesHostsAndVideoChannelAndPlaylistUrls() {
        assertTrue(YouTubeInterface.signable("https://www.youtube.com/youtubei/v1/browse".toHttpUrl()))
        assertFalse(YouTubeInterface.signable("http://www.youtube.com/youtubei/v1/browse".toHttpUrl()))
        assertFalse(YouTubeInterface.signable("https://evil.example/youtubei/v1/browse".toHttpUrl()))
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", YouTubeInterface.watchUrl("dQw4w9WgXcQ"))
        assertEquals(
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=PL_123-abc",
            YouTubeInterface.watchUrl("dQw4w9WgXcQ", "PL_123-abc"),
        )
        assertEquals(
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=PL_123-abc",
            YouTubeInterface.watchUrl("dQw4w9WgXcQ", "VLPL_123-abc"),
        )
        assertEquals(
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            YouTubeInterface.watchUrl("dQw4w9WgXcQ", "bad/list?x=1"),
        )
        assertNull(YouTubeInterface.watchUrl("bad/id?x=1"))
        assertEquals("https://www.youtube.com/channel/UC_x5XG1OV2P6uZZ5FSM9Ttw", YouTubeInterface.channelUrl("UC_x5XG1OV2P6uZZ5FSM9Ttw"))
        assertNull(YouTubeInterface.channelUrl("../etc"))
        assertEquals("https://www.youtube.com/playlist?list=WL", YouTubeInterface.playlistUrl("WL"))
        assertEquals("https://www.youtube.com/playlist?list=PL_123", YouTubeInterface.playlistUrl("VLPL_123"))
        assertNull(YouTubeInterface.playlistUrl("../etc"))
        assertEquals("VLWL", YouTubeInterface.playlistBrowseId("WL"))
        assertEquals("VLPL_123", YouTubeInterface.playlistBrowseId("PL_123"))
        assertEquals("VLPL_123", YouTubeInterface.playlistBrowseId("VLPL_123"))
        assertNull(YouTubeInterface.playlistBrowseId("bad/id"))
    }
}
