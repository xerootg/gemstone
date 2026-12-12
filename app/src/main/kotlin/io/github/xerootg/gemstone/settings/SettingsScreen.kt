package io.github.xerootg.gemstone.settings

import io.github.xerootg.gemstone.ui.scrollBar
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import io.github.xerootg.gemstone.Screen
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.motion.HeroOrigin
import io.github.xerootg.gemstone.motion.LocalTransition
import io.github.xerootg.gemstone.motion.Phase
import io.github.xerootg.gemstone.music.rememberPlace
import io.github.xerootg.gemstone.music.trackPlace
import io.github.xerootg.gemstone.ui.GemScreen
import io.github.xerootg.gemstone.ui.gemUnits

/** One entry of the settings list: a page it opens, or a system setting it acts on at once. */
internal sealed class SettingsEntry(val name: String) {
    class Opens(name: String, val screen: Screen) : SettingsEntry(name)
    class Acts(val setting: SystemSetting) : SettingsEntry(setting.title)
}

private fun page(page: SettingPage) = SettingsEntry.Opens(page.title, Screen.Setting(page))

/** The settings list from top to bottom: the settings, media sources, other accounts, backup, updates, then about. */
internal val SettingsEntries: List<SettingsEntry> = listOf(
    SettingsEntry.Acts(SystemSetting.HomeScreen),
    page(SettingPage.Theme),
    page(SettingPage.Accent),
    page(SettingPage.Typeface),
    page(SettingPage.Icons),
    page(SettingPage.HiddenApps),
    page(SettingPage.HomeSections),
    page(SettingPage.Transport),
    page(SettingPage.Tilt),
    SettingsEntry.Acts(SystemSetting.Contacts),
    SettingsEntry.Acts(SystemSetting.Notifications),
    page(SettingPage.Earbuds),
    page(SettingPage.YtMusic),
    page(SettingPage.Scrobbling),
    page(SettingPage.Storage),
    page(SettingPage.Automation),
    page(SettingPage.Conversations),
    SettingsEntry.Opens("media sources", Screen.Sources),
    page(SettingPage.Accounts),
    page(SettingPage.Backup),
    page(SettingPage.Updates),
    page(SettingPage.About),
)

/**
 * The settings list: the names of the settings, one to a row. Most open their own page, the
 * name growing into that page's header word, and the current values are seen there. The ones a
 * system screen or a permission decides act at once instead, and keep how they stand on a line
 * under the name, read again whenever the launcher comes back from that screen.
 */
@Composable
fun SettingsScreen(app: GemApp, requestContacts: () -> Unit, open: (Screen, HeroOrigin?) -> Unit) {
    val transition = LocalTransition.current
    // The launcher's own update shows under its row once found, whether on the page or on coming back to the launcher.
    val release by app.launcherUpdates.state.collectAsState()
    GemScreen("settings", contentTop = SettingsTop, contentMotion = { settingsListMotion() }) {
        val scroll = rememberScrollState()
        Column(Modifier.fillMaxSize().scrollBar(scroll).verticalScroll(scroll).navigationBarsPadding()) {
            Spacer(Modifier.height(gemUnits(SettingsLead)))
            for (entry in SettingsEntries) {
                when (entry) {
                    is SettingsEntry.Acts -> SystemSettingRow(app, entry.setting, requestContacts)
                    is SettingsEntry.Opens -> {
                        val place = rememberPlace()
                        SettingRow(
                            entry.name,
                            nameLines = 1,
                            detail = if (entry.screen == Screen.Setting(SettingPage.Updates)) releaseRowLine(release) else null,
                            // The header word stands in for the tapped name until the move is over.
                            nameModifier = Modifier.trackPlace(place).graphicsLayer {
                                alpha = if (transition.phase != Phase.Idle && transition.hiddenHeroKey == entry.name) 0f else 1f
                            },
                        ) { open(entry.screen, HeroOrigin(entry.name, place.rect)) }
                    }
                }
            }
            Spacer(Modifier.height(gemUnits(SettingsTail)))
        }
    }
}

/** A system setting's row: one tap opens its system screen or asks, and the line under the name says how it stands. */
@Composable
private fun SystemSettingRow(app: GemApp, setting: SystemSetting, requestContacts: () -> Unit) {
    val context = LocalContext.current
    val on = when (setting) {
        SystemSetting.HomeScreen -> readOnResume { isDefaultHome(context) }
        SystemSetting.Contacts -> app.contacts.granted.collectAsState().value
        SystemSetting.Notifications -> readOnResume { hasNotificationAccess(context) }
    }
    SettingRow(setting.title, nameLines = 1, detail = setting.line(on)) {
        setting.systemScreen?.let { context.openSystem(it) } ?: requestContacts()
    }
}
