package io.github.xerootg.zunelauncher.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import io.github.xerootg.zunelauncher.Screen
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.automation.HomeAssistantSettings
import io.github.xerootg.zunelauncher.automation.WebHookSettings
import io.github.xerootg.zunelauncher.automation.homeassistant.HA_PROVIDER
import io.github.xerootg.zunelauncher.automation.webhooks.HOOK_PROVIDER
import io.github.xerootg.zunelauncher.motion.HoldTiming

/**
 * Settings, automation: where every kind of action is set up and chosen, the automation page
 * itself only using what is chosen here. One part for each kind, in the order the page shows
 * them, under its name; a further kind adds its part to the list here.
 */
@Composable
internal fun AutomationPage(app: ZuneApp, open: (Screen) -> Unit) {
    // Its rows have hold menus, so the selected glow shows before one opens, as on the page.
    HoldTiming {
        SettingPageFrame(SettingPage.Automation.title) {
            SettingHint("choose what the automation page shows, and set up where it comes from. the page itself is only for using it.")
            for (source in app.automation.sources) {
                when (source.id) {
                    HA_PROVIDER -> {
                        KindHeading("home assistant")
                        HomeAssistantSettings(app, open)
                    }
                    HOOK_PROVIDER -> {
                        KindHeading("web hooks")
                        WebHookSettings(app, open)
                    }
                }
            }
        }
    }
}

/** The name over one kind's part of the page, heard as a heading. */
@Composable
private fun KindHeading(name: String) {
    SettingHint(name, Modifier.semantics { heading() }, top = 16f)
}
