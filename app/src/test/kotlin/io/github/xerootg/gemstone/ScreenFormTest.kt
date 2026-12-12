package io.github.xerootg.gemstone

import io.github.xerootg.gemstone.sources.Account
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which pages a press of home from another app leaves in place. */
class ScreenFormTest {
    @Test
    fun formsAreMarked() {
        listOf(
            Screen.Account(null, Account.HOME_ASSISTANT),
            Screen.ScrobbleAccount,
            Screen.YtMusicSignIn,
            Screen.BackupExport,
            Screen.BackupImport,
            Screen.RenameApp("app"),
            Screen.PlaceForm(null),
            Screen.WebHookForm(null),
            Screen.CommandForm("link", null),
            Screen.Feeds,
            Screen.MailAccountForm(null),
        ).forEach { assertTrue("$it", it is Screen.Form) }
    }

    @Test
    fun otherPagesAreNot() {
        listOf(Screen.Home, Screen.Settings, Screen.Sources, Screen.Apps, Screen.NowPlaying, Screen.YtMusicWarning, Screen.Automation())
            .forEach { assertFalse("$it", it is Screen.Form) }
    }
}
