package io.github.xerootg.zunelauncher.media

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OvertakenTest {
    @Test
    fun aRequestStaysLatestUntilAnotherIsMade() {
        val requests = Overtaken()
        val shuffle = requests.ask()
        assertTrue(requests.isLatest(shuffle))
        // An album played while the shuffle was still gathering its songs.
        val album = requests.ask()
        assertFalse(requests.isLatest(shuffle))
        assertTrue(requests.isLatest(album))
    }
}
