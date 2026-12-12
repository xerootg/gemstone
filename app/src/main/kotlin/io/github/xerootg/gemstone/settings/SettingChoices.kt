package io.github.xerootg.gemstone.settings

import io.github.xerootg.gemstone.data.AccentPick
import io.github.xerootg.gemstone.data.NotesView
import io.github.xerootg.gemstone.data.SettingValues

/** The settings that open a page of their own, by the name their row and header show. */
enum class SettingPage(val title: String) {
    Theme("theme"),
    Accent("accent"),
    Typeface("typeface"),
    Icons("app icons"),
    HiddenApps("hidden apps"),
    HomeSections("home sections"),
    Transport("now playing controls"),
    Tilt("tilt"),
    Earbuds("earbuds"),
    YtMusic("youtube music"),
    Scrobbling("scrobbling"),
    Storage("storage"),
    Automation("automation"),
    Conversations("conversations"),
    Accounts("accounts"),
    Backup("backup"),
    Updates("updates"),
    About("about"),
}

/**
 * One row on a setting's page: what it is called, and what is stored when it is picked. A
 * screen reader says [heard] for it where a short label alone could be misheard.
 */
data class Choice<T>(val label: String, val value: T, val heard: String = label)

val ThemeChoices = listOf(
    Choice("follows the system", SettingValues.THEME_SYSTEM),
    Choice("dark", SettingValues.THEME_DARK),
    Choice("light", SettingValues.THEME_LIGHT),
)

/** Whether the owner's own font files draw the launcher's type. */
val TypefaceChoices = listOf(Choice("selawik (built in)", false), Choice("your own fonts", true))

/** How home's "new" part shows notifications. */
val NotesViewChoices = listOf(
    Choice("newest per app", NotesView.NewestPerApp, heard = "each app with its newest notification"),
    Choice("grouped by app", NotesView.GroupedByApp, heard = "each app folding out to all its notifications"),
)

val IconChoices = listOf(Choice("shown in lists", true), Choice("hidden", false))

val TransportChoices = listOf(Choice("always shown", true), Choice("on touch", false))

val TiltChoices = listOf(Choice("on", true), Choice("off", false))

/** What keeping items on the phone may download over. */
val MobileDataChoices = listOf(
    Choice("wi-fi only", false, heard = "downloads over wi-fi only"),
    Choice("wi-fi and mobile data", true, heard = "downloads over wi-fi and mobile data"),
)

val EarPauseChoices = listOf(Choice("on", true), Choice("off", false))

/** Scrobbling as a whole. */
val ScrobbleChoices = listOf(Choice("on", true), Choice("off", false))

/** Each place audio comes from: spoken as what the choice does, as "off" is easily misheard among the rows. */
val ScrobbleSourceChoices = listOf(Choice("on", true, heard = "reported"), Choice("off", false, heard = "not reported"))

/** Following the system's accent first, then the fixed colours by [names], in palette order. */
fun accentChoices(names: List<String>): List<Choice<AccentPick>> =
    listOf(Choice<AccentPick>("follows the system", AccentPick.System)) +
        names.mapIndexed { index, name -> Choice(name, AccentPick.Fixed(index)) }
