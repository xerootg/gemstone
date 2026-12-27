package io.github.xerootg.gemstone.phone

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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

/** The phone's pages: the twist itself, the form that fills a speed dial slot, and a contact's own page. */
sealed interface PhonePage {
    /** The phone, on [section]. */
    data class Phone(val section: PhoneSection = PhoneSection.History) : PhonePage

    /** A contact picked for the next speed dial slot. */
    data object Pick : PhonePage

    /** A contact's own page, with [entry] the contact as the launcher read them. */
    data class Contact(val entry: DirectoryEntry) : PhonePage
}

/** The phone's twist, in order: what called last, who is one tap away, the keys, and who the launcher may read. */
enum class PhoneSection { History, SpeedDial, Keypad, Contacts }

/** How each of the phone's pages moves: the twist as a twist page of the library does, a form as a setting's page does, and a contact's page as an item's does. */
internal val PhonePage.motion: ScreenMotion
    get() = when (this) {
        is PhonePage.Phone -> ScreenMotion.SectionList
        PhonePage.Pick -> ScreenMotion.Form
        is PhonePage.Contact -> ScreenMotion.ItemPage
    }

/**
 * The phone as an app of its own: its own entry in the apps list and its own place in recent
 * apps, and the screen Android opens for a number that is dialed from anywhere. It draws in the
 * launcher's look, and back leaves it. Android's own incoming and live calls are answered on
 * their own screens (see [GemInCallService]); nothing here places or takes one by itself.
 */
class PhoneActivity : ComponentActivity() {
    private val app get() = application as GemApp

    /** How the phone was asked to open while it was already up; a new object each time, so two alike each act. */
    private class Arrival(val typed: String)

    private val arrived = mutableStateOf<Arrival?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val typed = number(intent)
        placeIfAsked(intent, typed)
        if (app.prefs.ownFonts) {
            lifecycleScope.launch { app.ownFonts.load() }
            holdFirstFrameUntil { app.ownFonts.ready }
        }
        setContent { Show(typed, arrived.value) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val typed = number(intent)
        placeIfAsked(intent, typed)
        arrived.value = Arrival(typed)
    }

    /** A CALL is a call now, not a number to type: placed here, and the calls' screens take it. */
    private fun placeIfAsked(intent: Intent, typed: String) {
        if (intent.action == Intent.ACTION_CALL && typed.isNotBlank() && app.phone.call(typed)) finish()
    }

    /** A number handed over by any app that asked to dial one: the keypad starts with it typed. */
    private fun number(intent: Intent?): String = intent?.data?.schemeSpecificPart.orEmpty()

    /** The phone's pages in the launcher's look, as the launcher's own screens are shown. */
    @Composable
    private fun Show(typed: String, arrived: Arrival?) {
        val scope = rememberCoroutineScope()
        val navigator = remember { GemNavigator<PhonePage>(scope, PhonePage.Phone()) { it.motion } }
        val overlay = remember { OverlayState() }
        val pivot = rememberPivotState(
            initialSection = if (typed.isNotBlank()) PhoneSection.Keypad.ordinal else PhoneSection.History.ordinal,
        ) { Tabs.size }
        // Only the page asked for last is followed: one still being followed when another arrives
        // is dropped for the new one's.
        LaunchedEffect(arrived == null) { if (arrived == null) follow(navigator, pivot, typed) }
        LaunchedEffect(arrived) { arrived?.let { follow(navigator, pivot, it.typed) } }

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

    /** Puts the phone where [typed] asks: a number lands on the keypad, typed and ready to call. */
    private suspend fun follow(navigator: GemNavigator<PhonePage>, pivot: PivotState, typed: String) {
        if (typed.isBlank()) return
        navigator.popToRoot()
        pivot.scrollTo(PhoneSection.Keypad.ordinal)
    }
}

/** One of the phone's pages, in the launcher's look. */
@Composable
internal fun PhonePageContent(page: PhonePage, app: GemApp, pivot: PivotState, open: (PhonePage) -> Unit) {
    when (page) {
        is PhonePage.Phone -> PhoneScreen(app, pivot, open)
        PhonePage.Pick -> PickScreen(app) { open(PhonePage.Phone(PhoneSection.SpeedDial)) }
        is PhonePage.Contact -> ContactScreen(app, page.entry)
    }
}
