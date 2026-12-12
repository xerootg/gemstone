package io.github.xerootg.gemstone.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import io.github.xerootg.gemstone.motion.HeroOrigin
import io.github.xerootg.gemstone.Screen
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.automation.CommandSettings
import io.github.xerootg.gemstone.automation.HomeAssistantSettings
import io.github.xerootg.gemstone.automation.WebHookSettings
import io.github.xerootg.gemstone.automation.homeassistant.HA_PROVIDER
import io.github.xerootg.gemstone.automation.webhooks.HOOK_PROVIDER
import io.github.xerootg.gemstone.motion.HoldTiming

/**
 * Settings, automation: where every kind of action is set up and chosen, the automation page
 * itself only using what is chosen here. One part for each kind, in the order the page shows
 * them, under its name; a further kind adds its part to the list here, and until it does it is
 * named with a line saying there is nothing to set up for it.
 */
@Composable
internal fun AutomationPage(app: GemApp, open: (Screen, HeroOrigin?) -> Unit) {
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
                    in app.automation.commands.map { it.id } -> {
                        val kind = app.automation.commands.first { it.id == source.id }
                        KindHeading(kind.title)
                        CommandSettings(app, kind, open)
                    }
                    // A kind without a part of its own yet is still named, so the way here from
                    // one of its actions never lands on a page that does not mention it.
                    else -> {
                        KindHeading(source.id)
                        SettingHint("its actions show on the automation page as it offers them; there is nothing to set up for it here yet")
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
