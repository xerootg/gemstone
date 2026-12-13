package io.github.xerootg.gemstone.settings

import io.github.xerootg.gemstone.ui.GemList
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import io.github.xerootg.gemstone.Screen
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.motion.HeroOrigin
import io.github.xerootg.gemstone.ui.GemScreen
import io.github.xerootg.gemstone.ui.SettingRow
import io.github.xerootg.gemstone.ui.SettingLink
import io.github.xerootg.gemstone.ui.SettingsTop

/** One entry of the settings list: a page it opens, or a system setting it acts on at once. */
internal sealed class SettingsEntry(val name: String) {
    class Opens(name: String, val screen: Screen) : SettingsEntry(name)
    class Acts(val setting: SystemSetting) : SettingsEntry(setting.title)
}

private fun page(page: SettingPage) = SettingsEntry.Opens(page.title, Screen.Setting(page))

/** The settings list from top to bottom: the settings (navigation apps among them), media sources, other accounts, backup, updates, then about. */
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
    SettingsEntry.Acts(SystemSetting.Bluetooth),
    SettingsEntry.Acts(SystemSetting.Wifi),
    SettingsEntry.Acts(SystemSetting.Sound),
    SettingsEntry.Acts(SystemSetting.Display),
    page(SettingPage.YtMusic),
    page(SettingPage.Scrobbling),
    page(SettingPage.Storage),
    page(SettingPage.Automation),
    page(SettingPage.Conversations),
    SettingsEntry.Opens("navigation apps", Screen.NavigationApps),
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
    // The launcher's own update shows under its row once found, whether on the page or on coming back to the launcher.
    val release by app.launcherUpdates.state.collectAsState()
    GemScreen("settings", contentTop = SettingsTop) {
        GemList {
            items(SettingsEntries) { entry ->
                when (entry) {
                    is SettingsEntry.Acts -> SystemSettingRow(app, entry.setting, requestContacts)
                    is SettingsEntry.Opens -> SettingLink(
                        entry.name,
                        nameLines = 1,
                        detail = if (entry.screen == Screen.Setting(SettingPage.Updates)) releaseRowLine(release) else null,
                    ) { open(entry.screen, it) }
                }
            }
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
        SystemSetting.Bluetooth -> readOnResume { isBluetoothOn(context) }
        SystemSetting.Wifi -> readOnResume { isWifiOn(context) }
        SystemSetting.Sound, SystemSetting.Display -> true
    }
    val connectedCount = if (setting == SystemSetting.Bluetooth) {
        app.audioDevices.devices.collectAsState().value.count { it.bluetoothDevice != null }
    } else {
        0
    }
    val detail = if (setting == SystemSetting.Bluetooth && on && connectedCount > 0) {
        val noun = if (connectedCount == 1) "audio device" else "audio devices"
        "bluetooth is on · $connectedCount $noun connected."
    } else {
        setting.line(on)
    }
    SettingRow(setting.title, nameLines = 1, detail = detail) {
        setting.systemScreen?.let { context.openSystem(it) } ?: requestContacts()
    }
}
