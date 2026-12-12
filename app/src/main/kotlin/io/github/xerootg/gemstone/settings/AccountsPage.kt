package io.github.xerootg.gemstone.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.Screen

/** The accounts page: every account the launcher signs in to that is not a media source. */
@Composable
internal fun AccountsSettings(app: GemApp, open: (Screen) -> Unit) {
    val vikunja by app.vikunja.account.state.collectAsState()
    SettingRow("vikunja", detail = vikunjaLine(vikunja)) { open(Screen.VikunjaAccount) }
    val nextcloud by app.nextcloud.account.state.collectAsState()
    SettingRow("nextcloud", detail = nextcloudLine(nextcloud)) { open(Screen.NextcloudAccount) }
    val keep by app.keepAccount.state.collectAsState()
    SettingRow("google keep", detail = keepLine(keep)) { open(Screen.KeepAccount) }
}
