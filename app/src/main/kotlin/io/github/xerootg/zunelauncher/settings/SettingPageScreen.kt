package io.github.xerootg.zunelauncher.settings

import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.NotificationManagerCompat
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.data.AccentPick
import io.github.xerootg.zunelauncher.data.Prefs
import io.github.xerootg.zunelauncher.motion.zuneMotion
import io.github.xerootg.zunelauncher.ui.LocalPalette
import io.github.xerootg.zunelauncher.ui.ZuneAccents
import io.github.xerootg.zunelauncher.ui.ZuneScreen
import io.github.xerootg.zunelauncher.ui.hasSystemAccent
import io.github.xerootg.zunelauncher.ui.systemAccent
import io.github.xerootg.zunelauncher.ui.zuneUnits

private fun isDefaultHome(context: Context): Boolean =
    Build.VERSION.SDK_INT >= 29 && context.getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_HOME)

private fun Context.openSystem(action: String) = startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

/**
 * One setting's own page. A setting with a few values lists them as rows, and picking one
 * applies it at once and stays here. A setting that a system screen or a permission decides
 * says in a line what it does, with one row that opens that screen or asks.
 */
@Composable
fun SettingPageScreen(app: ZuneApp, page: SettingPage, requestContacts: () -> Unit) {
    if (page == SettingPage.About) return AboutPage()
    val context = LocalContext.current
    val prefs = app.prefs
    SettingPageFrame(page.title) {
        when (page) {
            SettingPage.HomeScreen -> {
                SettingHint(if (isDefaultHome(context)) "this launcher is your home screen." else "another app is your home screen.")
                SettingRow("choose the home app") { context.openSystem(Settings.ACTION_HOME_SETTINGS) }
            }
            SettingPage.Theme -> Choices(ThemeChoices, prefs.theme, prefs::chooseTheme)
            SettingPage.Accent -> AccentChoices(prefs)
            SettingPage.Icons -> Choices(IconChoices, prefs.showIcons, prefs::chooseShowIcons)
            SettingPage.Transport -> {
                SettingHint("previous, play and next on now playing. on touch, a tap on the cover shows them.")
                Choices(TransportChoices, prefs.transportAlways, prefs::chooseTransportAlways)
            }
            SettingPage.Tilt -> {
                SettingHint(
                    if (app.tilt.animationsRemoved) {
                        "stopped while animations are removed in android settings."
                    } else {
                        "the screen swings like a card as the phone moves."
                    },
                )
                Choices(TiltChoices, prefs.tilt, prefs::chooseTilt)
            }
            SettingPage.Contacts -> {
                val granted by app.contacts.granted.collectAsState()
                SettingHint(if (granted) "contacts lists the people on this phone." else "contacts needs access to list the people on this phone.")
                SettingRow("allow access", blocked = if (granted) "already allowed." else null, onClick = requestContacts)
            }
            SettingPage.Notifications -> {
                // Read on every recomposition; returning from the system screen recomposes.
                val allowed = NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
                SettingHint(
                    if (allowed) "each app's row shows its newest notification." else "with access, each app's row shows its newest notification.",
                )
                SettingRow("open notification access") { context.openSystem(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) }
            }
            SettingPage.About -> Unit
        }
    }
}

/** The page under the header: a line saying what it does if it needs one, then its rows, scrolling if they run long. */
@Composable
private fun SettingPageFrame(title: String, content: @Composable ColumnScope.() -> Unit) {
    ZuneScreen(title, contentTop = SettingsTop, contentMotion = { zuneMotion(SettingPageMoves) }) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding()) {
            Spacer(Modifier.height(zuneUnits(SettingsLead)))
            content()
            Spacer(Modifier.height(zuneUnits(SettingsTail)))
        }
    }
}

@Composable
private fun <T> Choices(choices: List<Choice<T>>, current: T, choose: (T) -> Unit) {
    for (choice in choices) SettingRow(choice.label, selected = choice.value == current) { choose(choice.value) }
}

/** The accent's choices, each with a swatch of its colour before its name. */
@Composable
private fun AccentChoices(prefs: Prefs) {
    val palette = LocalPalette.current
    val system = systemAccent(LocalContext.current)
    val current = prefs.accent.pick(ZuneAccents.size, hasSystemAccent)
    for (choice in accentChoices(ZuneAccents.map { it.first })) {
        val colour = when (val pick = choice.value) {
            is AccentPick.Fixed -> ZuneAccents[pick.index].second
            AccentPick.System -> system?.let { if (palette.isDark) it.onDark else it.onLight }
        }
        SettingRow(
            choice.label,
            selected = choice.value == current,
            blocked = if (colour == null) "needs android 12 or later." else null,
            leading = { Swatch(colour ?: palette.faint) },
        ) { prefs.chooseAccent(choice.value) }
    }
}

/** A square of a colour, as tall as a row's name. */
@Composable
private fun Swatch(colour: Color) {
    Box(Modifier.size(zuneUnits(28f)).background(colour))
}
