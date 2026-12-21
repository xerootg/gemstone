package io.github.xerootg.gemstone.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Keeps the screens on the shared page shapes: a page's actions on the one toolbar, a page about
 * one person or conversation opening with the one identity row, a twist page's subject in its
 * strip's line, list text on the standard margin, people as picture rows, and menus on a hold.
 */
class PageIdiomRuleTest {
    private val root = File("src/main/kotlin/io/github/xerootg/gemstone")

    private val sources: Map<String, String> = root.walkTopDown()
        .filter { it.isFile && it.extension == "kt" }
        .associate { it.relativeTo(root).invariantSeparatorsPath to it.readText() }

    private fun source(path: String) = sources.getValue(path)

    /** The body of the function [name] in [path], up to the next top-level declaration. */
    private fun body(path: String, name: String): String {
        val text = source(path)
        val start = text.indexOf("fun $name(")
        assertTrue("$path has no $name", start >= 0)
        val next = Regex("""\n(?:@Composable\n)?(?:private |internal )?(?:fun|val|const|class|object) """).find(text, start + 1)
        return text.substring(start, next?.range?.first ?: text.length)
    }

    @Test
    fun theSourcesAreFound() {
        assertTrue(sources.size > 100)
        assertTrue("ui/Toolbar.kt" in sources && "ui/IdentityRow.kt" in sources)
    }

    /** One toolbar and one identity row, defined once, so no screen draws its own. */
    @Test
    fun theSharedPiecesAreDefinedOnce() {
        val toolbars = sources.filter { (_, text) -> "fun GemToolbar(" in text || "class ToolbarAction(" in text }.keys
        assertEquals(setOf("ui/Toolbar.kt"), toolbars)
        val identities = sources.filter { (_, text) -> Regex("""fun (IdentityRow|IdentityPage|WithLine)\(""").containsMatchIn(text) }.keys
        assertEquals(setOf("ui/IdentityRow.kt"), identities)
    }

    /** Pages with actions of their own put them on the toolbar at the top of their list. */
    @Test
    fun pagesWithActionsUseTheToolbar() {
        val pages = listOf(
            "calendar/CalendarScreen.kt",
            "clock/ClockScreen.kt",
            "contacts/ContactsScreen.kt",
            "messaging/ConversationScreen.kt",
            "navigation/NavigationScreen.kt",
            "videos/YouTubeChannelPage.kt",
            "videos/YouTubePlaylistPage.kt",
        )
        for (page in pages) assertTrue(page, "GemToolbar(" in source(page))
    }

    /** A page about one person or one conversation opens with who it is about. */
    @Test
    fun pagesAboutOneOpenWithTheIdentityRow() {
        assertTrue("IdentityPage(" in body("contacts/ContactsScreen.kt", "ContactDetailScreen"))
        assertTrue("IdentityPage(" in body("messaging/ConversationScreen.kt", "ConversationScreen"))
    }

    /** The conversation's actions stand on its toolbar, not as rows after the thread. */
    @Test
    fun theConversationKeepsNoActionRows() {
        val page = body("messaging/ConversationScreen.kt", "ConversationScreen")
        assertFalse("GemRow(" in page)
        assertTrue(page.indexOf("GemToolbar(") < page.indexOf("MessageBlock("))
    }

    /** Navigation's commands are on its toolbar and its configuration in settings. */
    @Test
    fun navigationKeepsCommandsOffItsList() {
        val page = body("navigation/NavigationScreen.kt", "NavigationScreen")
        for (command in listOf("\"open maps\",", "\"add a place\",", "\"navigation apps\"")) assertFalse(command, Regex("""GemRow\(\s*$command""").containsMatchIn(page))
        assertTrue("Screen.NavigationApps" in source("settings/SettingsScreen.kt"))
        assertTrue("Heading(\"places\"" in page)
    }

    /** The calendar's day is named in the strip's line; no title block stands under the strip. */
    @Test
    fun theCalendarDayIsInTheStripLine() {
        val calendar = source("calendar/CalendarScreen.kt")
        assertTrue("caption = " in calendar && "onCaption = " in calendar)
        assertFalse("DateHeading" in calendar)
    }

    /** Event text hangs from the standard margin: no picture or chip before it. */
    @Test
    fun eventRowsCarryNoLeadingMark() {
        assertFalse("leading =" in body("calendar/CalendarViews.kt", "EventRow"))
    }

    /** People in the contacts list are picture rows, as tall as the letter markers between them. */
    @Test
    fun contactsArePictureRows() {
        val list = body("contacts/ContactsScreen.kt", "ContactList")
        assertTrue("pictureRow = true" in list && "ContactPicture(" in list)
    }

    /** A tap on a subscription opens it; only a hold opens its menu, and the box is in the title's place. */
    @Test
    fun feedsOpenOnATap() {
        val page = source("podcasts/FeedsScreen.kt")
        assertFalse("onClick = menu" in page)
        assertTrue("Screen.PodcastShow(" in page)
        assertTrue("titleSlot = {" in page)
    }
}
