package io.github.xerootg.gemstone.phone

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.lifecycleScope
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.GemShell
import io.github.xerootg.gemstone.applyGemBars
import io.github.xerootg.gemstone.holdFirstFrameUntil
import io.github.xerootg.gemstone.motion.GemNavHost
import io.github.xerootg.gemstone.motion.GemNavigator
import io.github.xerootg.gemstone.motion.LocalBack
import io.github.xerootg.gemstone.motion.LocalFinish
import io.github.xerootg.gemstone.motion.ScreenMotion
import io.github.xerootg.gemstone.ui.OverlayState
import io.github.xerootg.gemstone.ui.PivotState
import io.github.xerootg.gemstone.ui.rememberPivotState
import kotlinx.coroutines.launch

/** The phone's pages: the twist itself, and the form that fills a speed dial slot. */
sealed interface PhonePage {
    /** The phone, on [section]. */
    data class Phone(val section: PhoneSection = PhoneSection.History) : PhonePage

    /** A contact picked for the next speed dial slot. */
    data object Pick : PhonePage
}

/** The phone's twist, in order: what called last, who is one tap away, and the keys. */
enum class PhoneSection { History, SpeedDial, Keypad }

/** How each of the phone's pages moves: the twist as a twist page of the library does, and a form as a setting's page does. */
internal val PhonePage.motion: ScreenMotion
    get() = when (this) {
        is PhonePage.Phone -> ScreenMotion.SectionList
        PhonePage.Pick -> ScreenMotion.Form
    }

/**
 * The phone as an app of its own: its own entry in the apps list and its own place in recent
 * apps, and the screen Android opens for a number that is dialed from anywhere. It draws in the
 * launcher's look, and back leaves it. Android's own incoming and live calls are answered on
 * their own screens (see [GemInCallService]); nothing here places or takes one by itself.
 */
class PhoneActivity : ComponentActivity() {
    private val app get() = application as GemApp

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val typed = number(intent)
        if (app.prefs.ownFonts) {
            lifecycleScope.launch { app.ownFonts.load() }
            holdFirstFrameUntil { app.ownFonts.ready }
        }
        setContent { Show(typed) }
    }

    /** A number handed over by any app that asked to dial one: the keypad starts with it typed. */
    private fun number(intent: Intent?): String = intent?.data?.schemeSpecificPart.orEmpty()

    /** The phone's pages in the launcher's look, as the launcher's own screens are shown. */
    @Composable
    private fun Show(typed: String) {
        val scope = rememberCoroutineScope()
        val navigator = remember { GemNavigator<PhonePage>(scope, PhonePage.Phone()) { it.motion } }
        val overlay = remember { OverlayState() }
        val pivot = rememberPivotState(
            initialSection = if (typed.isNotBlank()) PhoneSection.Keypad.ordinal else PhoneSection.History.ordinal,
        ) { Tabs.size }

        val back: () -> Unit = { if (!navigator.pop()) finish() }
        BackHandler(onBack = back)
        GemShell(
            app,
            overlay,
            ::applyGemBars,
            LocalBack provides back,
            LocalFinish provides { navigator.finish() },
        ) {
            GemNavHost(navigator) { page -> PhonePageContent(page, app, pivot, navigator::push) }
        }
    }
}

/** One of the phone's pages, in the launcher's look. */
@Composable
internal fun PhonePageContent(page: PhonePage, app: GemApp, pivot: PivotState, open: (PhonePage) -> Unit) {
    when (page) {
        is PhonePage.Phone -> PhoneScreen(app, pivot, open)
        PhonePage.Pick -> PickScreen(app) { open(PhonePage.Phone(PhoneSection.SpeedDial)) }
    }
}
