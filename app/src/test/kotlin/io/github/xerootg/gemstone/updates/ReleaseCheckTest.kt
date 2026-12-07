package io.github.xerootg.gemstone.updates

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Reading GitHub's answer for the newest release, from canned answers, and when to ask unbidden. */
class ReleaseCheckTest {
    private fun answer(tag: String, draft: Boolean = false) = """
        {"url": "https://api.github.com/repos/xerootg/gemstone/releases/1", "html_url": "https://example.org/elsewhere",
         "tag_name": "$tag", "name": "$tag", "draft": $draft, "prerelease": false,
         "assets": [{"name": "gemstone-0.2.9.apk", "size": 1}], "body": "notes"}
    """.trimIndent()

    @Test
    fun aNewerReleaseIsNamedWithItsVersionAndOwnPage() {
        val state = releaseState(parseRelease(answer("v0.2.10")), versionCode = 90)
        val release = (state as ReleaseState.Newer).release
        assertEquals("0.2.10", release.versionName)
        assertEquals(100L, release.versionCode)
        // The page is made from the tag, never taken from the answer.
        assertEquals("https://github.com/xerootg/gemstone/releases/tag/v0.2.10", release.page)
    }

    @Test
    fun theSameReleaseIsCurrent() {
        assertEquals(ReleaseState.Current(Release("v0.2.9", "0.2.9", 90), ahead = false), releaseState(parseRelease(answer("v0.2.9")), versionCode = 90))
    }

    @Test
    fun anOlderReleaseLeavesThisCopyAhead() {
        val state = releaseState(parseRelease(answer("v0.2.8")), versionCode = 90)
        assertTrue((state as ReleaseState.Current).ahead)
    }

    @Test
    fun aBuildBetweenTwoReleasesIsAheadOfTheOneBeforeAndBehindTheNext() {
        // Built from the code of release 9, numbered 9 * 10 + 1.
        assertTrue((releaseState(parseRelease(answer("v0.2.9")), versionCode = 91) as ReleaseState.Current).ahead)
        assertTrue(releaseState(parseRelease(answer("v0.2.10")), versionCode = 91) is ReleaseState.Newer)
    }

    @Test
    fun aReleaseNumberedTheOldWayIsStillOlderThanAnyNewRelease() {
        // Releases before the change used the build number itself as the code.
        assertTrue(releaseState(parseRelease(answer("v0.2.52")), versionCode = 51) is ReleaseState.Newer)
    }

    @Test
    fun aMalformedAnswerIsOneFailedLine() {
        for (bad in listOf("not json", "{}", """{"tag_name": 5}""", answer("0.2.9"), answer("v0.2"), answer("v0.2.x"), answer("v0.2.0"), answer("v0.2.9", draft = true), "[]")) {
            assertNull(bad, parseRelease(bad))
            assertTrue(releaseState(parseRelease(bad), 9) is ReleaseState.Failed)
        }
    }

    @Test
    fun theUnaskedCheckRunsOnlyOnAnUnmeteredNetworkAndAtMostOnceADay() {
        val now = 1_700_000_000_000L
        assertTrue(backgroundCheckDue(null, now, unmetered = true))
        assertFalse(backgroundCheckDue(null, now, unmetered = false))
        assertFalse(backgroundCheckDue(now - DAY_MS + 1, now, unmetered = true))
        assertTrue(backgroundCheckDue(now - DAY_MS, now, unmetered = true))
        assertFalse(backgroundCheckDue(now - 2 * DAY_MS, now, unmetered = false))
        // A clock set back past the last check does not stop checks for good.
        assertTrue(backgroundCheckDue(now + DAY_MS, now, unmetered = true))
    }
}
