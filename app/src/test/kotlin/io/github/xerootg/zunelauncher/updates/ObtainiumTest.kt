package io.github.xerootg.zunelauncher.updates

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The link handed to Obtainium, and which source addresses count as GitHub repositories. */
class ObtainiumTest {
    @Test
    fun theAddLinkCarriesTheRepositoryAsItIs() {
        assertEquals("obtainium://add/https://github.com/xerootg/zune-launcher", Obtainium.addLink(LauncherRepo.ADDRESS))
    }

    @Test
    fun aRepositoryAddressIsBroughtToItsPlainForm() {
        val plain = "https://github.com/Example-Org/my.app"
        for (address in listOf(
            plain, "$plain/", "$plain.git", "http://github.com/Example-Org/my.app", "https://www.github.com/Example-Org/my.app",
            "$plain/tree/main/android", "$plain#readme", "$plain?tab=readme", "  $plain  ", "HTTPS://GITHUB.COM/Example-Org/my.app",
        )) {
            assertEquals(address, plain, githubRepository(address)?.replace("GITHUB.COM", "github.com"))
        }
    }

    @Test
    fun anythingElseIsNoRepository() {
        for (address in listOf(
            null, "", "https://gitlab.com/example/app", "https://github.com/example", "https://github.com/", "https://github.com.evil.org/a/b",
            "https://codeberg.org/example/app", "ftp://github.com/a/b", "https://github.com/a/..", "https://github.com/-a/b", "https://github.com/a b/c",
        )) {
            assertNull(address, githubRepository(address))
        }
    }
}
