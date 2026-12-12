package io.github.xerootg.gemstone.market

import io.github.xerootg.gemstone.ui.GemList
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import io.github.xerootg.gemstone.Screen
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.media.InstallStep
import io.github.xerootg.gemstone.media.MarketProvider
import io.github.xerootg.gemstone.media.MarketResult
import io.github.xerootg.gemstone.media.MarketTrouble
import io.github.xerootg.gemstone.media.MarketUpdate
import io.github.xerootg.gemstone.media.marketCall
import io.github.xerootg.gemstone.media.updatableCount
import io.github.xerootg.gemstone.messaging.countWord
import io.github.xerootg.gemstone.motion.HeroOrigin
import io.github.xerootg.gemstone.music.PictureRow
import io.github.xerootg.gemstone.music.rememberPlace
import io.github.xerootg.gemstone.ui.LocalPalette
import io.github.xerootg.gemstone.ui.GemIcon
import io.github.xerootg.gemstone.ui.GemWideButton
import io.github.xerootg.gemstone.ui.gemUnits
import io.github.xerootg.gemstone.ui.Status
import io.github.xerootg.gemstone.ui.waiting
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Each app catalogue with its updates, following every catalogue's own list; null while it cannot work them out yet. */
@Composable
internal fun rememberUpdates(providers: List<MarketProvider>): List<Pair<MarketProvider, List<MarketUpdate>?>> {
    val flows = remember(providers) {
        val each = providers.mapNotNull { provider -> provider.apps?.updates?.let { flow -> combine(flow, flowOf(provider)) { list, p -> p to list } } }
        if (each.isEmpty()) flowOf(emptyList()) else combine(each) { it.toList() }
    }
    return flows.collectAsState(providers.mapNotNull { p -> p.apps?.let { p to it.updates.value } }).value
}

/** How many apps on the phone can be updated from the marketplace, across every catalogue; none counted while not known. */
@Composable
fun rememberUpdateCount(app: GemApp): Int = rememberUpdates(rememberProviders(app)).sumOf { updatableCount(it.second) }

/** The small line where a count of updates shows (under the marketplace on home, under apps): nothing when there are none. */
fun appUpdatesLine(count: Int): String? = when {
    count <= 0 -> null
    count == 1 -> "one app update"
    else -> "${countWord(count)} app updates"
}

/**
 * The apps section's updates: a row that updates every app that can be, then each catalogue's
 * updates under its name, as icon rows whose corner button updates that one app; a row opens
 * the app's page. Every update goes through the phone's installer, which asks the owner each
 * time, and updating all does them one after another. How each is going is a line under its row,
 * and so is why one cannot be updated from here, or why the catalogue would not start it. While
 * the updates cannot be worked out yet, a line says so rather than calling everything up to
 * date. The first time, update leads to the system switch that lets this launcher ask the
 * installer, and a line says what to do there.
 */
@Composable
internal fun UpdatesList(providers: List<MarketProvider>, open: (Screen, HeroOrigin?) -> Unit) {
    val context = LocalContext.current
    val palette = LocalPalette.current
    val all = rememberUpdates(providers)
    val count = all.sumOf { updatableCount(it.second) }
    val scope = rememberCoroutineScope()
    // One state read for every catalogue, every time, so the reads stay in step with the list.
    val busy = providers.map { it.apps?.updatingAll?.collectAsState()?.value == true }.any { it }
    var askedToAllow by remember { mutableStateOf(false) }
    // Why the catalogue would not start an app's update, by its key, until it is tapped again.
    val refused = remember { mutableStateMapOf<String, MarketTrouble>() }
    // The install switch is in system settings; each tap reads it afresh.
    val allowed: () -> Boolean = {
        InstallPermission.allowed(context).also { ok ->
            askedToAllow = !ok
            if (!ok) InstallPermission.ask(context)
        }
    }
    val why = when {
        busy -> "updating one app at a time; confirm each in the phone's installer"
        count == 0 && all.any { it.second == null } -> "updates show once the catalogue has been read"
        count == 0 && all.any { !it.second.isNullOrEmpty() } -> "none of these can be updated from here"
        count == 0 -> "every app from the catalogue is up to date"
        else -> null
    }
    GemList {
        item { Box(Modifier.height(gemUnits(16f))) }
        item {
            val label = if (count > 1) "update all ${countWord(count)}" else "update all"
            GemWideButton(GemIcon.Install, label, enabled = why == null, height = 72f) {
                if (allowed()) all.forEach { (provider, _) -> provider.apps?.updateAll() }
            }
        }
        why?.let { item { Status(it, color = palette.text.copy(alpha = 0.6f)) } }
        if (askedToAllow) item { Status("allow this launcher to install apps on the screen that opened, then tap update again") }
        for ((provider, updates) in all) {
            if (updates.isNullOrEmpty()) continue
            item(key = "heading-${provider.id}") { PartHeading(provider.name) }
            items(updates, key = { "${provider.id}-${it.app.key}" }) { update ->
                val key = "${provider.id}-${update.app.key}"
                UpdateRow(provider, update, refused[key], busy, open) {
                    refused.remove(key)
                    if (allowed()) provider.apps?.let { shelves ->
                        scope.launch {
                            val result = withContext(Dispatchers.Default) { marketCall { shelves.install(update.app.key) } }
                            (result as? MarketResult.Refused)?.let { refused[key] = it.trouble }
                        }
                    }
                }
            }
        }
    }
}

/**
 * One update: the app's row, its corner button updating it where it can be, then its one line:
 * why it cannot be updated from here, why the catalogue would not start it ([refused], tapped to
 * try again), or how its update is going. While updating all is [busy], no row starts one of
 * its own, so two never reach the installer at once.
 */
@Composable
private fun UpdateRow(provider: MarketProvider, update: MarketUpdate, refused: MarketTrouble?, busy: Boolean, open: (Screen, HeroOrigin?) -> Unit, install: () -> Unit) {
    val palette = LocalPalette.current
    val shelves = provider.apps ?: return
    val step by shelves.installing(update.app.key).collectAsState()
    val title = rememberPlace()
    val icon = rememberPlace()
    val entry = update.app
    PictureRow(
        entry.name,
        "from ${update.installedVersion} to ${update.version}",
        entry.icon,
        Modifier,
        title,
        icon,
        onPlay = install.takeIf { update.blocked == null && !busy && !step.busy && step != InstallStep.Done },
        cornerIcon = GemIcon.Install,
        cornerDescription = "update ${entry.name}",
    ) {
        open(Screen.MarketAppPage(provider.id, entry), HeroOrigin("market-app-${provider.id}-${entry.key}", title.rect, icon.rect))
    }
    val line = update.blocked ?: stepWords(step, installed = true)
    if (update.blocked == null && refused != null) {
        TroubleLine(refused, install, label = provider.name)
    } else if (line != null) {
        val shown = if (update.blocked == null && step == InstallStep.Checking) waiting(line) else line
        Status(shown, Modifier.padding(bottom = gemUnits(8f)).spokenAsStage(shown), color = if (update.blocked != null) palette.text.copy(alpha = 0.6f) else palette.text)
    }
}
