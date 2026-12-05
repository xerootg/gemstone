package io.github.xerootg.zunelauncher.settings

import io.github.xerootg.zunelauncher.ui.scrollBar
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import io.github.xerootg.zunelauncher.Screen
import io.github.xerootg.zunelauncher.motion.HeroOrigin
import io.github.xerootg.zunelauncher.motion.LocalTransition
import io.github.xerootg.zunelauncher.motion.Phase
import io.github.xerootg.zunelauncher.music.rememberPlace
import io.github.xerootg.zunelauncher.music.trackPlace
import io.github.xerootg.zunelauncher.ui.ZuneScreen
import io.github.xerootg.zunelauncher.ui.zuneUnits

/** One entry of the settings list: its name, and the page it opens. */
internal class SettingsEntry(val name: String, val screen: Screen)

/** The settings list from top to bottom: the pages with a setting, media sources, then about. */
internal val SettingsEntries = SettingPage.entries.filter { it != SettingPage.About }.map { SettingsEntry(it.title, Screen.Setting(it)) } +
    SettingsEntry("media sources", Screen.Sources) +
    SettingsEntry(SettingPage.About.title, Screen.Setting(SettingPage.About))

/**
 * The settings list: the names of the settings only, one to a row. Each opens its own page,
 * its name growing into that page's header word, and the current values are seen there.
 */
@Composable
fun SettingsScreen(open: (Screen, HeroOrigin?) -> Unit) {
    val transition = LocalTransition.current
    ZuneScreen("settings", contentTop = SettingsTop, contentMotion = { settingsListMotion() }) {
        val scroll = rememberScrollState()
        Column(Modifier.fillMaxSize().scrollBar(scroll).verticalScroll(scroll).navigationBarsPadding()) {
            Spacer(Modifier.height(zuneUnits(SettingsLead)))
            for (entry in SettingsEntries) {
                val place = rememberPlace()
                SettingRow(
                    entry.name,
                    nameLines = 1,
                    // The header word stands in for the tapped name until the move is over.
                    nameModifier = Modifier.trackPlace(place).graphicsLayer {
                        alpha = if (transition.phase != Phase.Idle && transition.hiddenHeroKey == entry.name) 0f else 1f
                    },
                ) { open(entry.screen, HeroOrigin(entry.name, place.rect)) }
            }
            Spacer(Modifier.height(zuneUnits(SettingsTail)))
        }
    }
}
