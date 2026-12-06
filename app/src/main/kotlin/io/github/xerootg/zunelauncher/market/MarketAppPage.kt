package io.github.xerootg.zunelauncher.market

import io.github.xerootg.zunelauncher.ui.hangFrom
import android.os.Process
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.xerootg.zunelauncher.Screen
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.apps.launchApp
import io.github.xerootg.zunelauncher.data.AppEntry
import io.github.xerootg.zunelauncher.media.AppShelves
import io.github.xerootg.zunelauncher.media.InstallStep
import io.github.xerootg.zunelauncher.media.MarketApp
import io.github.xerootg.zunelauncher.media.MarketAppDetails
import io.github.xerootg.zunelauncher.media.MarketProvider
import io.github.xerootg.zunelauncher.media.MarketResult
import io.github.xerootg.zunelauncher.media.MarketTrouble
import io.github.xerootg.zunelauncher.media.marketCall
import io.github.xerootg.zunelauncher.motion.HeroOrigin
import io.github.xerootg.zunelauncher.motion.LocalEntryKeep
import io.github.xerootg.zunelauncher.motion.zunePress
import io.github.xerootg.zunelauncher.music.CroppedArt
import io.github.xerootg.zunelauncher.music.EmptyLine
import io.github.xerootg.zunelauncher.music.ListHeading
import io.github.xerootg.zunelauncher.music.LoadingLine
import io.github.xerootg.zunelauncher.ui.LocalPalette
import io.github.xerootg.zunelauncher.ui.ToolbarAction
import io.github.xerootg.zunelauncher.ui.TypeText
import androidx.compose.ui.unit.sp
import io.github.xerootg.zunelauncher.ui.ZuneIcon
import io.github.xerootg.zunelauncher.ui.ZunePivot
import io.github.xerootg.zunelauncher.ui.ZuneScreen
import io.github.xerootg.zunelauncher.ui.ZuneToolbar
import io.github.xerootg.zunelauncher.ui.ZuneType
import io.github.xerootg.zunelauncher.ui.zuneUnits
import io.github.xerootg.zunelauncher.ui.onCanvas
import io.github.xerootg.zunelauncher.updates.Obtainium
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * One app: a twist of its details and its screenshots, with its name under the strip and its
 * icon dim behind the page.
 */
@Composable
fun MarketAppPage(app: ZuneApp, providerId: String, entry: MarketApp, open: (Screen, HeroOrigin?) -> Unit) {
    val provider = rememberProvider(app, providerId)
    val ready = rememberSourcesReady(app)
    // The last install's line is let go when this page leaves the back stack, not when the twist
    // swipes to the screenshots or an app opened from here comes back.
    LocalEntryKeep.current.keep("install-line", listOf(provider, entry.key)) {
        launch {
            try {
                awaitCancellation()
            } finally {
                provider?.apps?.forget(entry.key)
            }
        }
    }
    Box(Modifier.fillMaxSize()) {
        MarketBackdrop(entry.icon)
        ZuneScreen(entry.name.lowercase(), contentTop = 65f, contentRise = 0f) {
            val shelves = provider?.apps
            if (provider == null || shelves == null) return@ZuneScreen StripPageLine { if (ready) EmptyLine(NoLongerSetUp) else LoadingLine() }
            ZunePivot(listOf("details", "screenshots"), stripMoves = StoreStripMoves, caption = entry.name) { page ->
                if (page == 0) Details(app, provider, shelves, entry, open) else Screenshots(app, provider, entry, open)
            }
        }
    }
}

/**
 * The app's details under its toolbar. Not on the phone, the toolbar has install; on it, open,
 * and update when the catalogue has a newer version. Install and update hand the app to the
 * phone's own installer, which asks the owner; the first time this launcher is not yet allowed to
 * ask, the tap leads to the system switch for that instead, and a line says what to do there.
 * How an install goes is one line under the toolbar; a failed one is tapped to try again. An
 * app whose source is a GitHub repository also has add to Obtainium, which hands that repository
 * to Obtainium's own add screen. An action that cannot be used stays greyed with a line saying why.
 *
 * Then the facts (version, size, licence, publisher, what is on the phone), what the catalogue
 * warns of the app, its summary and description, and what it can reach on the phone. It is read
 * again when the catalogue's copy changes, and when apps on the phone come or go.
 */
@Composable
private fun Details(app: ZuneApp, provider: MarketProvider, shelves: AppShelves, entry: MarketApp, open: (Screen, HeroOrigin?) -> Unit) {
    val context = LocalContext.current
    val recovery = rememberRecovery(app, open)
    val scope = rememberCoroutineScope()
    val step by shelves.installing(entry.key).collectAsState()
    var attempt by remember { mutableIntStateOf(0) }
    val shown = rememberShownDetails(app, shelves, entry.key, attempt)
    val answer = shown?.answer
    val details = (answer as? MarketResult.Found)?.value
    val launch = shown?.launch
    // The install permission is changed in system settings, so it is read again on every return.
    var resumes by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        resumes++
        onPauseOrDispose { }
    }
    val allowed by produceState(true, resumes) { value = withContext(Dispatchers.Default) { InstallPermission.allowed(context) } }
    // Obtainium may be installed or removed while away, so this too is read on every return. Until
    // the first read is in (null), add to Obtainium is greyed without a line, not called missing.
    val obtainium by produceState<Boolean?>(null, resumes) { value = withContext(Dispatchers.Default) { Obtainium.installed(context) } }
    var obtainiumFailed by remember { mutableStateOf(false) }
    var askedToAllow by remember { mutableStateOf(false) }
    var refused by remember { mutableStateOf<MarketTrouble?>(null) }
    val install: () -> Unit = {
        refused = null
        if (!InstallPermission.allowed(context)) {
            askedToAllow = true
            InstallPermission.ask(context)
        } else {
            scope.launch {
                val result = withContext(Dispatchers.Default) { marketCall { shelves.install(entry.key) } }
                refused = (result as? MarketResult.Refused)?.trouble
            }
        }
    }
    Listing {
        item {
            val follow = details?.source?.let { source -> ToolbarAction(ZuneIcon.Add, "add to obtainium", enabled = obtainium == true) { obtainiumFailed = !Obtainium.add(context, source) } }
            ZuneToolbar(actions(details, step, launch != null, install) { launch?.let { launchApp(app, it) } } + listOfNotNull(follow), Modifier.padding(top = zuneUnits(16f)), gap = 20f)
        }
        details?.let { blockedLine(it, launch != null) }
        if (details?.source != null && obtainium == false) item { EmptyLine(Obtainium.NotInstalled, color = LocalPalette.current.text.copy(alpha = 0.6f)) }
        if (obtainiumFailed) item { EmptyLine("obtainium could not be opened") }
        if (askedToAllow && !allowed) item { EmptyLine("allow this launcher to install apps on the screen that opened, then tap install again") }
        stepLine(step, details?.installed, install)
        // Tapping the line tries the install again.
        refused?.let { trouble -> item { TroubleLine(trouble, install, recovery.signIn) } }
        when {
            answer == null -> item { LoadingLine() }
            answer is MarketResult.Refused -> item { TroubleLine(answer.trouble, { recovery.retry(); attempt++ }, recovery.signIn) }
        }
        if (details != null) facts(details)
    }
}

/**
 * The app's details as last read, and its entry in the launcher's own list when it is on the
 * phone, so opening it goes the launcher's way: failures caught, and the launch noted for recents.
 */
private class ShownDetails(val answer: MarketResult<MarketAppDetails>, val launch: AppEntry?)

/**
 * The app's details, asked off the main thread: null while first asking and while asking again
 * after a failure was tapped. They are read again when the catalogue's copy changes, when apps on
 * the phone come or go, and when an install finishes; the last answer stays meanwhile, so the
 * toolbar does not flicker between open and a greyed install.
 */
@Composable
private fun rememberShownDetails(app: ZuneApp, shelves: AppShelves, key: String, attempt: Int): ShownDetails? {
    return produceState<ShownDetails?>(null, shelves, key, attempt) {
        value = null
        val finished = shelves.installing(key).map { it == InstallStep.Done }.distinctUntilChanged()
        combine(shelves.revision, app.apps.apps, finished) { _, onPhone, _ -> onPhone }.collectLatest { onPhone ->
            value = withContext(Dispatchers.Default) {
                val answer = marketCall { shelves.app(key) }
                // Installs from here go to this profile, so its copy is the one opened.
                val launch = (answer as? MarketResult.Found)?.value?.packageName?.let { name ->
                    onPhone.firstOrNull { it.component.packageName == name && it.user == Process.myUserHandle() }
                }
                ShownDetails(answer, launch)
            }
        }
    }.value
}

/** Install, or open and update, by what is on the phone; greyed while there is nothing to act on. */
private fun actions(details: MarketAppDetails?, step: InstallStep, opens: Boolean, install: () -> Unit, open: () -> Unit): List<ToolbarAction> {
    val free = details != null && details.blocked == null && !step.busy
    return when {
        details?.installed != true -> listOf(ToolbarAction(ZuneIcon.Install, "install", enabled = free, run = install))
        details.update -> listOf(ToolbarAction(ZuneIcon.Open, "open", enabled = opens, run = open), ToolbarAction(ZuneIcon.Install, "update", enabled = free, run = install))
        else -> listOf(ToolbarAction(ZuneIcon.Open, "open", enabled = opens, run = open))
    }
}

/** Why an action in the toolbar is greyed, when one is. */
private fun LazyListScope.blockedLine(details: MarketAppDetails, opens: Boolean) {
    val why = when {
        details.blocked != null && (!details.installed || details.update) -> details.blocked
        details.installed && !opens -> "it has nothing to open from here"
        else -> null
    } ?: return
    item { EmptyLine(why, color = LocalPalette.current.text.copy(alpha = 0.6f)) }
}

/**
 * How an install is going, in one line; a failed one is tapped to start again. One that finished
 * says so only while the app is still on the phone ([installed]).
 */
private fun LazyListScope.stepLine(step: InstallStep, installed: Boolean?, install: () -> Unit) {
    val line = stepWords(step, installed) ?: return
    item {
        val palette = LocalPalette.current
        val tap = if (step is InstallStep.Failed) Modifier.zunePress(highlight = palette.text, role = Role.Button, onClick = install) else Modifier
        EmptyLine(line, tap.spokenAsStage(line))
    }
}

/** An install's step as its one line; nothing while idle, nor once done unless the app is still on the phone ([installed]). */
internal fun stepWords(step: InstallStep, installed: Boolean?): String? = when (step) {
    InstallStep.Idle -> null
    InstallStep.Done -> if (installed == true) "installed" else null
    is InstallStep.Downloading -> "downloading, ${step.percent}%"
    InstallStep.Checking -> "checking the download"
    InstallStep.Confirming -> "confirm in the phone's installer"
    is InstallStep.Failed -> step.line
}

private fun LazyListScope.facts(details: MarketAppDetails) {
    item { Box(Modifier.height(zuneUnits(20f))) }
    if (details.version.isNotBlank()) item { Fact("version", details.version) }
    details.size?.let { item { Fact("size", sizeWords(it)) } }
    details.licence?.takeIf { it.isNotBlank() }?.let { item { Fact("licence", it) } }
    if (details.app.publisher.isNotBlank()) item { Fact("publisher", details.app.publisher) }
    item { Fact("on this phone", details.installedVersion?.let { "version $it" } ?: "not installed") }
    if (details.warnings.isNotEmpty()) {
        item { Gap(4f) }
        item { Heading("the catalogue warns") }
        items(details.warnings) { Paragraph(it, top = 0f, bottom = 6f) }
    }
    if (details.summary.isNotBlank()) item { Paragraph(details.summary, top = 20f, weight = FontWeight.Bold) }
    if (details.description.isNotBlank()) item { Paragraph(details.description, top = if (details.summary.isNotBlank()) 8f else 20f) }
    if (details.access.isNotEmpty()) {
        item { Gap(8f) }
        item { Heading("what it can reach") }
        items(details.access) { Paragraph(it, top = 0f, bottom = 4f) }
    }
    if (details.copyright.isNotBlank()) item { Paragraph(details.copyright, top = 24f) }
    item { Gap(16f) }
}

/** A heading within the details, marked as one so a screen reader can move between them. */
@Composable
private fun Heading(text: String) = Box(Modifier.semantics { heading() }) { ListHeading(text) }

@Composable
private fun Gap(units: Float) = Box(Modifier.height(zuneUnits(units)))

/**
 * Wrapping text in the description's type, its first line's box [top] units below what comes
 * before it (placed by its baseline) and [bottom] units clear of what follows. It runs from 8 in
 * to the screen's edge.
 */
@Composable
private fun Paragraph(text: String, top: Float, bottom: Float = 0f, weight: FontWeight? = null) {
    val palette = LocalPalette.current
    val style = ZuneType.Description.let { if (weight != null) it.copy(fontWeight = weight) else it }
    BasicText(
        text,
        Modifier.padding(start = zuneUnits(8f)).hangFrom(top, style).padding(bottom = zuneUnits(bottom)),
        style = style.copy(color = palette.text).onCanvas(),
    )
}

/**
 * A label in the heaviest face followed on the same line by its value, in the light face and
 * dimmed, on lines 16 units apart. A long value (a licence, the version on the phone) wraps to a
 * second line and is cut at the edge after it.
 */
@Composable
private fun Fact(label: String, value: String) {
    val palette = LocalPalette.current
    TypeText(
        buildAnnotatedString {
            // A span takes no outline stroke, so the label is plain bold.
            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append("$label ") }
            withStyle(SpanStyle(color = palette.text.copy(alpha = 0.6f))) { append(value) }
        },
        FactStyle.copy(color = palette.text),
        Modifier.padding(start = zuneUnits(8f)),
        maxLines = 2,
    )
}

/** A fact's type: the action size, its lines 16 units apart. */
private val FactStyle = ZuneType.Action.copy(lineHeight = 24.sp)

/** A download's size the way people say it: kilobytes under a megabyte, else megabytes to one place. */
internal fun sizeWords(bytes: Long): String = when {
    bytes < 1_000_000 -> "${(bytes + 999) / 1000} KB"
    else -> "%.1f MB".format(java.util.Locale.ROOT, bytes / 1_000_000.0)
}

/** The app's screenshots two across, read a page at a time. */
@Composable
private fun Screenshots(app: ZuneApp, provider: MarketProvider, entry: MarketApp, open: (Screen, HeroOrigin?) -> Unit) {
    val shelf = rememberShelf("screenshots", listOf(provider), entry.key) { it, page -> it.apps?.screenshots(entry.key, page) }
    val recovery = rememberRecovery(app, open)
    Listing {
        shelfParts(shelf, empty = "no screenshots", none = "no screenshots", recovery = recovery) { part ->
            items(part.items.chunked(2)) { pair ->
                Row {
                    for (picture in pair) {
                        val place = part.items.indexOf(picture) + 1
                        val spoken = "screenshot $place of ${part.items.size}${if (part.more) " so far" else ""}"
                        // The picture at the top of its tile, centred across it.
                        Box(Modifier.size(zuneUnits(136f), zuneUnits(100f)).semantics { contentDescription = spoken }, contentAlignment = Alignment.TopCenter) {
                            CroppedArt(picture, zuneUnits(132f), zuneUnits(96f))
                        }
                    }
                }
            }
        }
    }
}
