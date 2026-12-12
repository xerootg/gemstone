package io.github.xerootg.gemstone.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import io.github.xerootg.gemstone.motion.HeroOrigin
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.Screen
import io.github.xerootg.gemstone.ui.SettingRow
import io.github.xerootg.gemstone.ui.SettingLink

/** The accounts page: every account the launcher signs in to that is not a media source. */
@Composable
internal fun AccountsSettings(app: GemApp, open: (Screen, HeroOrigin?) -> Unit) {
    val vikunja by app.vikunja.account.state.collectAsState()
    SettingLink("vikunja", detail = vikunjaLine(vikunja)) { open(Screen.VikunjaAccount, it) }
    val nextcloud by app.nextcloud.state.collectAsState()
    SettingLink("nextcloud", detail = nextcloudLine(nextcloud.phase)) { open(Screen.NextcloudAccount, it) }
    val keep by app.keepAccount.state.collectAsState()
    SettingLink("google keep", detail = keepLine(keep)) { open(Screen.KeepAccount, it) }
}
