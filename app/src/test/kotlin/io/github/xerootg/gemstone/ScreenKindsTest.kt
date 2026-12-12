package io.github.xerootg.gemstone

import io.github.xerootg.gemstone.motion.ScreenMotion
import io.github.xerootg.gemstone.settings.SettingPage
import io.github.xerootg.gemstone.sources.Account
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Each screen's kind, and that screens take their motion from it rather than building their own. */
class ScreenKindsTest {
    @Test
    fun everySettingPageMovesAsOne() {
        (SettingPage.entries.map { Screen.Setting(it) } + listOf(Screen.Sources, Screen.YtMusicWarning, Screen.KeepAccount))
            .forEach { assertEquals("$it", ScreenMotion.SettingPage, it.motion) }
    }

    @Test
    fun everyFormMovesAsASettingPage() {
        listOf(
            Screen.Account(null, Account.HOME_ASSISTANT),
            Screen.ScrobbleAccount,
            Screen.YtMusicSignIn,
            Screen.KeepSignIn,
            Screen.VikunjaAccount,
            Screen.BackupExport,
            Screen.BackupImport,
            Screen.RenameApp("app"),
            Screen.PlaceForm(null),
            Screen.WebHookForm(null),
            Screen.CommandForm("link", null),
            Screen.Feeds,
            Screen.MailAccountForm(null),
        ).forEach { assertEquals("$it", ScreenMotion.SettingPage, it.motion) }
    }

    @Test
    fun theSettingsListAndHomeFadeUpOnReturn() {
        assertEquals(ScreenMotion.SettingsList, Screen.Settings.motion)
        assertEquals(ScreenMotion.Home, Screen.Home.motion)
        assertTrue(Screen.Settings.motion.timing.fadesUpOnReturn)
    }

    @Test
    fun listPagesAreLibraryLists() {
        listOf(Screen.Music, Screen.Apps, Screen.Contacts, Screen.Calendar, Screen.Podcasts, Screen.Videos, Screen.Automation())
            .forEach { assertEquals("$it", ScreenMotion.LibraryList, it.motion) }
    }

    @Test
    fun turningScreensFlip() {
        assertTrue(Screen.VideoPlayer.motion.timing.flips)
    }

    /**
     * Outside the motion code a screen names its kind and nothing more: no table of moves of its
     * own, and no rows fading in one by one. Now playing, whose many parts each move their own
     * way, is the one screen that keeps its parts' moves beside it.
     */
    @Test
    fun screensDoNotBuildTheirOwnMoves() {
        val root = File("src/main/kotlin/io/github/xerootg/gemstone")
        assertTrue("sources at ${root.absolutePath}", root.isDirectory)
        val own = root.walk()
            .filter { it.isFile && it.extension == "kt" }
            .filter { it.parentFile.name != "motion" && it.name != "NowPlayingScreen.kt" }
            .filter { file -> file.readText().let { "Moves(" in it || "Move(Away" in it } }
            .map { it.relativeTo(root).path }
            .toList()
        assertEquals(emptyList<String>(), own)
    }
}
