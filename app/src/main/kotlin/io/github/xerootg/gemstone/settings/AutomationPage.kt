package io.github.xerootg.gemstone.settings

import androidx.compose.runtime.Composable
import io.github.xerootg.gemstone.motion.HeroOrigin
import io.github.xerootg.gemstone.Screen
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.automation.CommandSettings
import io.github.xerootg.gemstone.automation.HomeAssistantSettings
import io.github.xerootg.gemstone.automation.WebHookSettings
import io.github.xerootg.gemstone.automation.homeassistant.HA_PROVIDER
import io.github.xerootg.gemstone.automation.webhooks.HOOK_PROVIDER
import io.github.xerootg.gemstone.motion.HoldTiming
import io.github.xerootg.gemstone.ui.Explain
import io.github.xerootg.gemstone.ui.GroupGap
import io.github.xerootg.gemstone.ui.Heading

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
            Explain("choose what the automation page shows, and set up where it comes from. the page itself is only for using it.")
            for (source in app.automation.sources) {
                when (source.id) {
                    HA_PROVIDER -> {
                        Heading("home assistant", gap = GroupGap)
                        HomeAssistantSettings(app, open)
                    }
                    HOOK_PROVIDER -> {
                        Heading("web hooks", gap = GroupGap)
                        WebHookSettings(app, open)
                    }
                    in app.automation.commands.map { it.id } -> {
                        val kind = app.automation.commands.first { it.id == source.id }
                        Heading(kind.title, gap = GroupGap)
                        CommandSettings(app, kind, open)
                    }
                    // A kind without a part of its own yet is still named, so the way here from
                    // one of its actions never lands on a page that does not mention it.
                    else -> {
                        Heading(source.id, gap = GroupGap)
                        Explain("its actions show on the automation page as it offers them; there is nothing to set up for it here yet")
                    }
                }
            }
        }
    }
}
