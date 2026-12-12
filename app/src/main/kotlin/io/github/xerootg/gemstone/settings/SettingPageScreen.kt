package io.github.xerootg.gemstone.settings

import io.github.xerootg.gemstone.ui.scrollBar
import android.os.Process
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.selectableGroup
import androidx.compose.ui.semantics.semantics
import io.github.xerootg.gemstone.Screen
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.apps.AppIcon
import io.github.xerootg.gemstone.chats.ChatLinkSettings
import io.github.xerootg.gemstone.data.AccentPick
import io.github.xerootg.gemstone.data.Prefs
import io.github.xerootg.gemstone.motion.gemMotion
import io.github.xerootg.gemstone.ui.LocalPalette
import io.github.xerootg.gemstone.ui.GemAccents
import io.github.xerootg.gemstone.ui.GemScreen
import io.github.xerootg.gemstone.ui.hasSystemAccent
import io.github.xerootg.gemstone.ui.systemAccent
import io.github.xerootg.gemstone.ui.gemUnits

/**
 * One setting's own page. A setting with a few values lists them as rows, and picking one
 * applies it at once and stays here. The settings a system screen or a permission decides have
 * no page: their rows on the settings list act at once.
 */
@Composable
fun SettingPageScreen(
    app: GemApp,
    page: SettingPage,
    requestEarbuds: () -> Unit,
    open: (Screen) -> Unit,
) {
    if (page == SettingPage.About) return AboutPage()
    if (page == SettingPage.Automation) return AutomationPage(app, open)
    val prefs = app.prefs
    SettingPageFrame(page.title) {
        when (page) {
            SettingPage.Theme -> Choices(ThemeChoices, prefs.theme, prefs::chooseTheme)
            SettingPage.Accent -> AccentChoices(prefs)
            SettingPage.Typeface -> TypefaceSettings(app)
            SettingPage.Icons -> Choices(IconChoices, prefs.showIcons, prefs::chooseShowIcons)
            SettingPage.HiddenApps -> HiddenApps(app)
            SettingPage.HomeSections -> HomeSectionsSettings(prefs)
            SettingPage.Transport -> {
                SettingHint("previous, play and next on now playing. on touch, a tap on the cover shows them.")
                Choices(TransportChoices, prefs.transportAlways, prefs::chooseTransportAlways)
            }
            SettingPage.Tilt -> {
                SettingHint(
                    if (app.tilt.animationsRemoved) {
                        "stopped while animations are removed in android settings."
                    } else {
                        "the screen swings like a card as the phone moves."
                    },
                )
                Choices(TiltChoices, prefs.tilt, prefs::chooseTilt)
            }
            SettingPage.Earbuds -> EarbudsPage(app, requestEarbuds)
            SettingPage.YtMusic -> YtMusicSettings(app, open)
            SettingPage.Scrobbling -> ScrobblingSettings(app, open)
            SettingPage.Storage -> StorageSettings(app)
            SettingPage.Accounts -> AccountsSettings(app, open)
            SettingPage.Conversations -> ChatLinkSettings(app, open)
            SettingPage.Backup -> BackupSettings(app, open)
            SettingPage.Updates -> UpdatesSettings(app)
            SettingPage.About, SettingPage.Automation -> Unit
        }
    }
}

/** The page under the header: a line saying what it does if it needs one, then its rows, scrolling if they run long. */
@Composable
internal fun SettingPageFrame(title: String, content: @Composable ColumnScope.() -> Unit) {
    GemScreen(title, contentTop = SettingsTop, contentMotion = { gemMotion(SettingPageMoves) }) {
        val scroll = rememberScrollState()
        Column(Modifier.fillMaxSize().scrollBar(scroll).verticalScroll(scroll).navigationBarsPadding()) {
            Spacer(Modifier.height(gemUnits(SettingsLead)))
            content()
            Spacer(Modifier.height(gemUnits(SettingsTail)))
        }
    }
}

/** One setting's choices; [spoken] names the setting to a screen reader when a page holds several. */
@Composable
internal fun <T> Choices(choices: List<Choice<T>>, current: T, choose: (T) -> Unit, spoken: String? = null) {
    ChoiceGroup {
        for (choice in choices) {
            SettingRow(choice.label, selected = choice.value == current, spoken = spoken?.let { "$it, ${choice.heard}" }) { choose(choice.value) }
        }
    }
}

/** Holds one setting's choices, so a screen reader hears them as one group of which one is picked. */
@Composable
internal fun ChoiceGroup(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.semantics { selectableGroup() }, content = content)
}

/**
 * The hidden apps by the launcher's names for them, each shown in the lists again with a tap.
 * Hidden apps stay installed and keep their notifications.
 */
@Composable
private fun HiddenApps(app: GemApp) {
    val apps by app.apps.apps.collectAsState()
    val hidden by app.prefs.hiddenApps.collectAsState()
    val shown = apps.filter { it.key in hidden }
    if (shown.isEmpty()) {
        SettingHint("no apps are hidden. hold an app and choose hide to keep it out of the apps list, search and history.")
        return
    }
    SettingHint("hidden apps stay installed and keep their notifications. tap one to show it in your lists again. a paused work profile's apps are listed once it is back.")
    // Two profiles' copies of one app are told apart by the icon's work badge, or with icons
    // off, by a word after the name.
    val me = remember { Process.myUserHandle() }
    for (entry in shown) {
        SettingRow(
            if (app.prefs.showIcons || entry.user == me) entry.label else "${entry.label} (work)",
            clickLabel = "show again",
            leading = if (app.prefs.showIcons) ({ AppIcon(app.apps, entry) }) else null,
        ) { app.prefs.hideApp(entry.key, false) }
    }
}

/** The accent's choices, each with a swatch of its colour before its name. */
@Composable
private fun AccentChoices(prefs: Prefs) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val system = remember(LocalConfiguration.current) { systemAccent(context) }
    val current = prefs.accent.pick(GemAccents.size, hasSystemAccent)
    val choices = remember { accentChoices(GemAccents.map { it.first }) }
    ChoiceGroup {
        for (choice in choices) {
            val colour = when (val pick = choice.value) {
                is AccentPick.Fixed -> GemAccents[pick.index].second
                AccentPick.System -> system?.let { if (palette.isDark) it.onDark else it.onLight }
            }
            SettingRow(
                choice.label,
                selected = choice.value == current,
                blocked = if (colour == null) "needs android 12 or later." else null,
                leading = { Swatch(colour ?: palette.faint) },
            ) { prefs.chooseAccent(choice.value) }
        }
    }
}

/** A square of a colour, as tall as a row's name. */
@Composable
private fun Swatch(colour: Color) {
    Box(Modifier.size(gemUnits(28f)).background(colour))
}
