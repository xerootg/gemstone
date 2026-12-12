package io.github.xerootg.gemstone.videos

import io.github.xerootg.gemstone.backup.BackupSummary
import io.github.xerootg.gemstone.backup.Snapshot
import io.github.xerootg.gemstone.backup.Stored
import io.github.xerootg.gemstone.data.SettingValues
import io.github.xerootg.gemstone.data.StoredFiles
import io.github.xerootg.gemstone.sources.youtube.YouTubePage
import io.github.xerootg.gemstone.sources.youtube.YouTubePlaylist
import io.github.xerootg.gemstone.sources.youtube.YouTubeResult
import io.github.xerootg.gemstone.sources.youtube.YouTubeTrouble
import io.github.xerootg.gemstone.sources.youtube.YouTubeVideo
import io.github.xerootg.gemstone.sources.ytmusic.YtMusicAccount
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class VideosYouTubeTest {
    @Test
    fun videoSectionsAlwaysPlacesYouTubeAfterPhone() {
        assertEquals(emptyList<String>(), videoSections(hasServerVideos = false, hasYouTubeVideos = false))
        assertEquals(listOf("films", "television", "phone"), videoSections(hasServerVideos = true, hasYouTubeVideos = false))
        assertEquals(
            listOf("phone", "subscriptions", "recommended", "playlists", "channels", "search"),
            videoSections(hasServerVideos = false, hasYouTubeVideos = true),
        )
        assertEquals(
            listOf("films", "television", "phone", "subscriptions", "recommended", "playlists", "channels", "search"),
            videoSections(hasServerVideos = true, hasYouTubeVideos = true),
        )
    }

    @Test
    fun playlistLineJoinsCountAndAuthor() {
        assertEquals("12 videos · Owner", YouTubePlaylist("PL1", "Saved", "Owner", "12 videos", null).line)
        assertEquals("42 videos", YouTubePlaylist("WL", "Watch Later", "", "42 videos", null).line)
        assertEquals("Owner", YouTubePlaylist("PL2", "Empty", "Owner", "", null).line)
        assertEquals("", YouTubePlaylist("PL3", "Plain", "", "", null).line)
    }

    @Test
    fun settingValuesDefaultsYtVideosOffAndReadsStoredFlag() {
        assertFalse(SettingValues.read(emptyMap<String, Any>()).ytVideos)
        assertTrue(SettingValues.read(mapOf(SettingValues.KEY_YT_VIDEOS to true)).ytVideos)
    }

    @Test
    fun backupSummaryShowsYtVideosWhenOnAndKeepsExistingLineWhenOff() {
        val base = Snapshot(
            settings = mapOf(
                StoredFiles.SETTINGS to mapOf(SettingValues.KEY_YT_MUSIC to Stored.Flag(true)),
                StoredFiles.SIGN_INS to mapOf(YtMusicAccount.KEY to Stored.Secret("s")),
            ),
            files = emptyMap(),
        )
        assertTrue(BackupSummary.of(base).contains("youtube music: on, signed in"))

        val withVideos = base.copy(
            settings = base.settings + (
                StoredFiles.SETTINGS to mapOf(
                    SettingValues.KEY_YT_MUSIC to Stored.Flag(true),
                    SettingValues.KEY_YT_VIDEOS to Stored.Flag(true),
                )
            ),
        )
        assertTrue(BackupSummary.of(withVideos).contains("youtube music: on, videos: on, signed in"))
    }

    @Test
    fun feedStatePaginatesDeduplicatesRefreshesAndClearsOnSignedOut() = runTest {
        var failNext = false
        val state = YouTubeFeedState<YouTubeVideo>(this, YouTubeVideo::videoId) { token, _ ->
            if (failNext) {
                YouTubeResult.Failed(YouTubeTrouble.SignedOut)
            } else if (token == null) {
                YouTubeResult.Ok(
                    YouTubePage(
                        listOf(
                            YouTubeVideo("v1", "One", "Chan", "UC1", "5:00", "1h ago", "", null),
                            YouTubeVideo("v2", "Two", "Chan", "UC1", "6:00", "2h ago", "", null),
                        ),
                        "tok2",
                    ),
                )
            } else {
                YouTubeResult.Ok(
                    YouTubePage(
                        listOf(
                            YouTubeVideo("v2", "Two dup", "Chan", "UC1", "6:00", "2h ago", "", null),
                            YouTubeVideo("v3", "Three", "Chan", "UC1", "7:00", "3h ago", "", null),
                        ),
                        null,
                    ),
                )
            }
        }

        state.load(fresh = false)
        advanceUntilIdle()
        assertEquals(listOf("v1", "v2"), state.items.map { it.videoId })
        assertEquals("tok2", state.continuation)
        assertNull(state.trouble)

        state.loadMore()
        advanceUntilIdle()
        assertEquals(listOf("v1", "v2", "v3"), state.items.map { it.videoId })
        assertNull(state.continuation)

        failNext = true
        state.load(fresh = true)
        advanceUntilIdle()
        assertTrue(state.items.isEmpty())
        assertEquals(YouTubeTrouble.SignedOut, state.trouble)
        assertNull(state.moreTrouble)
    }

    @Test
    fun feedStateSeparatesPaginationTroubleFromRefreshTrouble() = runTest {
        var failMore: YouTubeTrouble? = YouTubeTrouble.Unreachable
        val state = YouTubeFeedState<YouTubeVideo>(this, YouTubeVideo::videoId) { token, _ ->
            if (token == null) {
                YouTubeResult.Ok(
                    YouTubePage(
                        listOf(YouTubeVideo("v1", "One", "Chan", "UC1", "5:00", "1h ago", "", null)),
                        "tok2",
                    ),
                )
            } else {
                failMore?.let { YouTubeResult.Failed(it) } ?: YouTubeResult.Ok(
                    YouTubePage(
                        listOf(YouTubeVideo("v2", "Two", "Chan", "UC1", "6:00", "2h ago", "", null)),
                        null,
                    ),
                )
            }
        }

        state.load(fresh = false)
        advanceUntilIdle()
        assertEquals(listOf("v1"), state.items.map { it.videoId })

        state.loadMore()
        advanceUntilIdle()
        assertEquals(listOf("v1"), state.items.map { it.videoId })
        assertNull(state.trouble)
        assertEquals(YouTubeTrouble.Unreachable, state.moreTrouble)

        failMore = null
        state.loadMore()
        advanceUntilIdle()
        assertEquals(listOf("v1", "v2"), state.items.map { it.videoId })
        assertNull(state.moreTrouble)
    }

    @Test
    fun aFeedWaitsInTheListFrameUntilItsFirstPageAndThenSaysWhenItIsEmpty() = runTest {
        var page = emptyList<YouTubeVideo>()
        var fail: YouTubeTrouble? = null
        val state = YouTubeFeedState<YouTubeVideo>(this, YouTubeVideo::videoId) { _, _ ->
            fail?.let { YouTubeResult.Failed(it) } ?: YouTubeResult.Ok(YouTubePage(page, null))
        }
        // Not asked for yet: the frame's loading line stands in, and there is no empty line.
        assertTrue(state.waiting)
        assertNull(state.emptyLine("none"))
        state.load(fresh = false)
        assertTrue(state.waiting)
        assertNull(state.emptyLine("none"))
        advanceUntilIdle()
        // Read and empty: the frame's empty line, no longer waiting.
        assertFalse(state.waiting)
        assertEquals("none", state.emptyLine("none"))
        // A trouble line says what went wrong instead of the empty line.
        fail = YouTubeTrouble.Unreachable
        state.load(fresh = true)
        advanceUntilIdle()
        assertFalse(state.waiting)
        assertNull(state.emptyLine("none"))
        // With rows in, a refresh keeps them on screen rather than waiting again.
        fail = null
        page = listOf(YouTubeVideo("v1", "One", "Chan", "UC1", "5:00", "1h ago", "", null))
        state.load(fresh = true)
        advanceUntilIdle()
        state.load(fresh = true)
        assertFalse(state.waiting)
        assertNull(state.emptyLine("none"))
        advanceUntilIdle()
    }
}
