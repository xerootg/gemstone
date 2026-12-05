package io.github.xerootg.zunelauncher.automation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import io.github.xerootg.zunelauncher.Screen
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.automation.homeassistant.HA_PROVIDER
import io.github.xerootg.zunelauncher.automation.webhooks.HOOK_PROVIDER
import io.github.xerootg.zunelauncher.motion.HoldTiming
import io.github.xerootg.zunelauncher.ui.ZuneHoldSheet
import io.github.xerootg.zunelauncher.ui.ZunePivot
import io.github.xerootg.zunelauncher.ui.ZuneScreen

/**
 * The automation page: actions on other systems, as a twist whose sections come from the
 * sources that exist and what is set up in each. Opened at [focus] (from a pin that does not
 * fire by itself), it starts on that action's section with the action in view.
 *
 * A guarded action's confirmation is drawn over the whole page; only a completed hold there
 * fires it, and it fires through the same firer as every other action. Leaving the launcher
 * cancels it.
 */
@Composable
fun AutomationScreen(app: ZuneApp, focus: String?, open: (Screen) -> Unit) {
    val sections by app.automation.sections.collectAsState()
    var confirming by remember { mutableStateOf<Confirmation?>(null) }
    val onConfirm: (Confirmation) -> Unit = { confirming = it }
    // A confirmation is never left waiting on screen for when the phone comes out again.
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { confirming = null }
    Box(Modifier.fillMaxSize()) {
        ZuneScreen("automation", contentTop = 65f) {
            HoldTiming {
                // A new pager when the sections change, so it starts on the right one.
                key(sections) {
                    val pager = rememberPagerState(app.automation.sectionIndex(focus, sections)) { sections.size }
                    ZunePivot(sections.map { it.title }, pager = pager) { page ->
                        SectionPage(app, sections[page], focus, open, onConfirm)
                    }
                }
            }
        }
        confirming?.let { confirm ->
            val action = confirm.action
            // A fresh sheet for each confirmation, so a code typed for one door is never there for another.
            key(confirm) {
                ZuneHoldSheet(
                    title = "${action.verb} ${action.name.lowercase()}?",
                    holdLabel = "hold to ${action.verb}",
                    note = "press and hold until it fills; letting go sooner does nothing",
                    askCode = action.needsCode,
                    onConfirmed = { code ->
                        confirming = null
                        app.automation.firer.fire(afterHold(confirm, code))
                    },
                    onCancel = { confirming = null },
                )
            }
        }
    }
}

/**
 * One section's rows. Home Assistant and the web hooks have pages of their own; any other
 * source is shown through the generic section, so a new kind needs nothing here.
 */
@Composable
private fun SectionPage(app: ZuneApp, section: Section, focus: String?, open: (Screen) -> Unit, onConfirm: (Confirmation) -> Unit) {
    when (section.source) {
        HA_PROVIDER -> HaPage(app, section.title, focus, open, onConfirm)
        HOOK_PROVIDER -> WebHookSection(app, focus, open, onConfirm)
        else -> app.automation.sources.firstOrNull { it.id == section.source }?.let { GenericSection(app, it, focus, onConfirm) }
    }
}
