package io.github.xerootg.gemstone

import io.github.xerootg.gemstone.motion.ScreenMotion
import io.github.xerootg.gemstone.settings.SettingPage
import io.github.xerootg.gemstone.sources.Account
import io.github.xerootg.gemstone.videos.PlainListMoves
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
        listOf(Screen.Apps, Screen.Navigation, Screen.MessagingApps, Screen.ShortcutPicker)
            .forEach { assertEquals("$it", ScreenMotion.LibraryList, it.motion) }
        assertEquals(
            ScreenMotion.ItemPage,
            Screen.YouTubeChannel(io.github.xerootg.gemstone.sources.youtube.YouTubeChannel("UC123", "Test", "@test", "", null)).motion,
        )
        assertEquals(
            ScreenMotion.ItemPage,
            Screen.YouTubePlaylist(io.github.xerootg.gemstone.sources.youtube.YouTubePlaylist("PL123", "Saved", "Owner", "12 videos", null)).motion,
        )
    }

    @Test
    fun libraryTwistPagesAreSectionLists() {
        listOf(Screen.Music, Screen.Contacts, Screen.Calendar, Screen.Podcasts, Screen.Videos, Screen.Automation())
            .forEach { assertEquals("$it", ScreenMotion.SectionList, it.motion) }
    }

    /** With no twist, the videos page is a plain list and still rises in and sinks back as one. */
    @Test
    fun thePlainVideosListKeepsAListsMoves() {
        assertEquals(ScreenMotion.LibraryList.content, PlainListMoves)
        assertEquals(65f, PlainListMoves.enterForward!!.away.y, 0f)
    }

    /**
     * Every twist sits in a page's content block, so it takes the block's move onto its sections
     * and its strip moves on its own; and no screen moves sections by itself, so every change of
     * section is the twist's own timed move.
     */
    @Test
    fun everyTwistTakesItsPagesContentMoveAndOwnsItsChanges() {
        val root = File("src/main/kotlin/io/github/xerootg/gemstone")
        val files = root.walk().filter { it.isFile && it.extension == "kt" }.toList()
        val twists = files.filter { "GemPivot(" in it.readText() && it.name != "Pivot.kt" }
        assertTrue(twists.size >= 10)
        assertEquals(emptyList<String>(), twists.filter { "GemScreen(" !in it.readText() }.map { it.name })
        val ownMoves = files.filter { it.name != "PivotState.kt" && "animateScrollToPage" in it.readText() }.map { it.name }
        assertEquals(emptyList<String>(), ownMoves)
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
