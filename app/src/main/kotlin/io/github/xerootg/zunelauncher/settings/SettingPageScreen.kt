package io.github.xerootg.zunelauncher.settings

import io.github.xerootg.zunelauncher.ui.scrollBar
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.selectableGroup
import androidx.compose.ui.semantics.semantics
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.xerootg.zunelauncher.Screen
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.apps.AppIcon
import io.github.xerootg.zunelauncher.data.AccentPick
import io.github.xerootg.zunelauncher.data.Prefs
import io.github.xerootg.zunelauncher.motion.zuneMotion
import io.github.xerootg.zunelauncher.ui.LocalPalette
import io.github.xerootg.zunelauncher.ui.ZuneAccents
import io.github.xerootg.zunelauncher.ui.ZuneScreen
import io.github.xerootg.zunelauncher.ui.hasSystemAccent
import io.github.xerootg.zunelauncher.ui.systemAccent
import io.github.xerootg.zunelauncher.ui.zuneUnits

/** Whether this launcher is the home app: the home role from Android 10, before it whichever app answers home. */
private fun isDefaultHome(context: Context): Boolean =
    if (Build.VERSION.SDK_INT >= 29) {
        context.getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_HOME)
    } else {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        context.packageManager.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName == context.packageName
    }

/**
 * [read] now and again each time the launcher comes back to the front, for facts that a
 * system screen this page opened can change while the launcher is away.
 */
@Composable
private fun <T> readOnResume(read: () -> T): T {
    var value by remember { mutableStateOf(read()) }
    LifecycleResumeEffect(Unit) {
        value = read()
        onPauseOrDispose {}
    }
    return value
}

private fun Context.openSystem(action: String) = startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

/**
 * One setting's own page. A setting with a few values lists them as rows, and picking one
 * applies it at once and stays here. A setting that a system screen or a permission decides
 * says in a line what it does, with one row that opens that screen or asks.
 */
@Composable
fun SettingPageScreen(
    app: ZuneApp,
    page: SettingPage,
    requestContacts: () -> Unit,
    requestEarbuds: () -> Unit,
    onOpen: (Screen) -> Unit,
) {
    if (page == SettingPage.About) return AboutPage()
    val context = LocalContext.current
    val prefs = app.prefs
    SettingPageFrame(page.title) {
        when (page) {
            SettingPage.HomeScreen -> {
                val isHome = readOnResume { isDefaultHome(context) }
                SettingHint(if (isHome) "this launcher is your home screen." else "another app is your home screen.")
                SettingRow("choose the home app") { context.openSystem(Settings.ACTION_HOME_SETTINGS) }
            }
            SettingPage.Theme -> Choices(ThemeChoices, prefs.theme, prefs::chooseTheme)
            SettingPage.Accent -> AccentChoices(prefs)
            SettingPage.Icons -> Choices(IconChoices, prefs.showIcons, prefs::chooseShowIcons)
            SettingPage.HiddenApps -> HiddenApps(app)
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
                val allowed = readOnResume { NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName) }
                SettingHint(
                    if (allowed) "each app's row shows its newest notification." else "with access, each app's row shows its newest notification.",
                )
                SettingRow("open notification access") { context.openSystem(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) }
            }
            SettingPage.Earbuds -> EarbudsPage(app, requestEarbuds)
            SettingPage.YtMusic -> {
                SettingHint(YtMusicHint)
                val on by prefs.ytMusic.collectAsState()
                Choices(YtMusicChoices, on, prefs::chooseYtMusic)
            }
            SettingPage.Scrobbling -> ScrobblingSettings(app, onOpen)
            SettingPage.About -> Unit
        }
    }
}

/** What turning on the YouTube Music catalogue means, in three plain sentences. */
private const val YtMusicHint = "youtube music in the marketplace uses the service's unofficial interface, so it can stop working " +
    "whenever the service changes. using it this way is outside the service's terms of service. " +
    "while it is on, it is also asked about each artist whose page you open, and the artist of the song on now playing."

/** The page under the header: a line saying what it does if it needs one, then its rows, scrolling if they run long. */
@Composable
private fun SettingPageFrame(title: String, content: @Composable ColumnScope.() -> Unit) {
    ZuneScreen(title, contentTop = SettingsTop, contentMotion = { zuneMotion(SettingPageMoves) }) {
        val scroll = rememberScrollState()
        Column(Modifier.fillMaxSize().scrollBar(scroll).verticalScroll(scroll).navigationBarsPadding()) {
            Spacer(Modifier.height(zuneUnits(SettingsLead)))
            content()
            Spacer(Modifier.height(zuneUnits(SettingsTail)))
        }
    }
}

/** One setting's choices; [spoken] names the setting to a screen reader when a page holds several. */
@Composable
internal fun <T> Choices(choices: List<Choice<T>>, current: T, choose: (T) -> Unit, spoken: String? = null) {
    ChoiceGroup {
        for (choice in choices) {
            SettingRow(choice.label, selected = choice.value == current, spoken = spoken?.let { "$it, ${choice.heard}" }) { choose(choice.value) }
        }
    }
}

/** Holds one setting's choices, so a screen reader hears them as one group of which one is picked. */
@Composable
internal fun ChoiceGroup(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.semantics { selectableGroup() }, content = content)
}

/**
 * The hidden apps by the launcher's names for them, each shown in the lists again with a tap.
 * Hidden apps stay installed and keep their notifications.
 */
@Composable
private fun HiddenApps(app: ZuneApp) {
    val apps by app.apps.apps.collectAsState()
    val hidden by app.prefs.hiddenApps.collectAsState()
    val shown = apps.filter { it.key in hidden }
    if (shown.isEmpty()) {
        SettingHint("no apps are hidden. hold an app and choose hide to keep it out of the apps list, search and history.")
        return
    }
    SettingHint("hidden apps stay installed and keep their notifications. tap one to show it in your lists again. a paused work profile's apps are listed once it is back.")
    // Two profiles' copies of one app are told apart by the icon's work badge, or with icons
    // off, by a word after the name.
    val me = remember { Process.myUserHandle() }
    for (entry in shown) {
        SettingRow(
            if (app.prefs.showIcons || entry.user == me) entry.label else "${entry.label} (work)",
            clickLabel = "show again",
            leading = if (app.prefs.showIcons) ({ AppIcon(app.apps, entry) }) else null,
        ) { app.prefs.hideApp(entry.key, false) }
    }
}

/** The accent's choices, each with a swatch of its colour before its name. */
@Composable
private fun AccentChoices(prefs: Prefs) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val system = remember(LocalConfiguration.current) { systemAccent(context) }
    val current = prefs.accent.pick(ZuneAccents.size, hasSystemAccent)
    val choices = remember { accentChoices(ZuneAccents.map { it.first }) }
    ChoiceGroup {
        for (choice in choices) {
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
}

/** A square of a colour, as tall as a row's name. */
@Composable
private fun Swatch(colour: Color) {
    Box(Modifier.size(zuneUnits(28f)).background(colour))
}
