package io.github.xerootg.zunelauncher.updates

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Reading GitHub's answer for the newest release, from canned answers, and when to ask unbidden. */
class ReleaseCheckTest {
    private fun answer(tag: String, draft: Boolean = false) = """
        {"url": "https://api.github.com/repos/xerootg/zune-launcher/releases/1", "html_url": "https://example.org/elsewhere",
         "tag_name": "$tag", "name": "$tag", "draft": $draft, "prerelease": false,
         "assets": [{"name": "zune-launcher-0.2.9.apk", "size": 1}], "body": "notes"}
    """.trimIndent()

    @Test
    fun aNewerReleaseIsNamedWithItsVersionAndOwnPage() {
        val state = releaseState(parseRelease(answer("v0.2.10")), versionCode = 9)
        val release = (state as ReleaseState.Newer).release
        assertEquals("0.2.10", release.versionName)
        assertEquals(10L, release.versionCode)
        // The page is made from the tag, never taken from the answer.
        assertEquals("https://github.com/xerootg/zune-launcher/releases/tag/v0.2.10", release.page)
    }

    @Test
    fun theSameReleaseIsCurrent() {
        assertEquals(ReleaseState.Current(Release("v0.2.9", "0.2.9", 9), ahead = false), releaseState(parseRelease(answer("v0.2.9")), versionCode = 9))
    }

    @Test
    fun anOlderReleaseLeavesThisCopyAhead() {
        val state = releaseState(parseRelease(answer("v0.2.8")), versionCode = 9)
        assertTrue((state as ReleaseState.Current).ahead)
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
