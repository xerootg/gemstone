package io.github.xerootg.zunelauncher.settings

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.core.app.NotificationManagerCompat
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.media.MediaId
import io.github.xerootg.zunelauncher.offline.KeepState
import io.github.xerootg.zunelauncher.offline.KeepStates
import io.github.xerootg.zunelauncher.offline.KeptBook
import io.github.xerootg.zunelauncher.offline.Offline
import io.github.xerootg.zunelauncher.offline.OfflineRules
import io.github.xerootg.zunelauncher.offline.OfflineUsage
import io.github.xerootg.zunelauncher.sources.ytmusic.YtMusicSource
import io.github.xerootg.zunelauncher.ui.LocalOverlay
import io.github.xerootg.zunelauncher.ui.LocalPalette
import io.github.xerootg.zunelauncher.ui.MenuAction
import io.github.xerootg.zunelauncher.ui.ZuneText
import io.github.xerootg.zunelauncher.ui.ZuneType
import io.github.xerootg.zunelauncher.ui.hangFrom
import io.github.xerootg.zunelauncher.ui.zuneUnits
import kotlinx.coroutines.delay

/** How often the room taken is read again while the page is open, so it follows downloads and playing. */
private const val UsageEveryMs = 2_000L

/**
 * The storage page: how much room offline listening takes, as plain lines; the cache's size,
 * whether keeping may use mobile data, clearing the cache, the download notification, then every
 * kept album, podcast and item with how it is doing. A tap on one offers to remove it.
 */
@Composable
internal fun ColumnScope.StorageSettings(app: ZuneApp) {
    val offline = app.offline
    val cacheBytes by offline.settings.cacheBytes.collectAsState()
    val mobileData by offline.settings.mobileData.collectAsState()
    val book by offline.kept.collectAsState()
    val states by offline.states.collectAsState()
    val names by app.library.names.collectAsState()
    var usage by remember { mutableStateOf<OfflineUsage?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            usage = offline.usage()
            delay(UsageEveryMs)
        }
    }

    SettingHint("what you play from a server or a catalogue is cached on the phone as it plays, so playing it again needs no connection. what you keep offline stays until you remove it.")
    Facts(usage)

    Heading("cache size")
    SettingHint("the most the cache holds. kept items do not count, and are never cleared to make room.", top = 4f)
    Choices(OfflineRules.CacheSizes.map { Choice(OfflineRules.sizeWords(it), it) }, cacheBytes, offline.settings::chooseCacheBytes, spoken = "cache size")
    SettingRow("clear cache", blocked = if (usage?.cachedBytes == 0L) "the cache is empty." else null, clickLabel = "clear the cache; kept items stay") { offline.clearCache() }

    Heading("keeping offline")
    Choices(MobileDataChoices, mobileData, offline.settings::chooseMobileData, spoken = "keeping offline")
    NotificationRow()

    Heading("kept offline")
    Kept(offline, book, states, names)
}

/** The room taken, as the information pages show facts: the main lines large and bold, what is free dimmed under them. */
@Composable
private fun Facts(usage: OfflineUsage?) {
    val palette = LocalPalette.current
    Box(Modifier.padding(start = zuneUnits(8f), top = zuneUnits(16f))) {
        if (usage == null) return@Box
        ZuneText("${OfflineRules.sizeWords(usage.keptBytes)} kept offline", ZuneType.InfoMain, Modifier.hangFrom(0f, ZuneType.InfoMain))
        ZuneText("${OfflineRules.sizeWords(usage.cachedBytes)} in the cache", ZuneType.InfoMain, Modifier.hangFrom(28f, ZuneType.InfoMain))
        ZuneText("${OfflineRules.sizeWords(usage.freeBytes)} free on the phone", ZuneType.SettingLine, Modifier.hangFrom(56f, ZuneType.SettingLine), color = palette.text.copy(alpha = 0.6f))
    }
}

@Composable
private fun Heading(text: String) {
    SettingHint(text, Modifier.semantics { heading() }, top = 24f)
}

/**
 * The download notification needs the owner's yes from Android 13; before that it is always shown.
 * Asked for here, where keeping offline is set up, rather than at the first keep.
 */
@Composable
private fun NotificationRow() {
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(NotificationManagerCompat.from(context).areNotificationsEnabled()) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    SettingRow(
        "show download progress",
        blocked = when {
            allowed -> "already shown in a notification."
            Build.VERSION.SDK_INT < 33 -> "notifications for this launcher are off in android settings."
            else -> null
        },
    ) { if (Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS) }
}

/**
 * Every kept album, playlist and podcast, then each item kept by itself, with its state. An item
 * whose source has left the library (a catalogue switched off) stays listed, greyed, saying so: it
 * plays again once its source is back.
 */
@Composable
private fun Kept(offline: Offline, book: KeptBook, states: Map<String, KeepState>, names: Set<String>) {
    val overlay = LocalOverlay.current
    if (book.items.isEmpty()) {
        SettingHint("nothing yet. hold a song, album, book or episode, or use the keep button on its page, and choose keep offline.", top = 4f)
        return
    }
    for (group in book.groups.values.sortedBy { it.title.lowercase() }) {
        val state = offline.groupState(group.key)
        val count = if (group.members.size == 1) "one item" else "${group.members.size} items"
        SettingRow(group.title, line = listOfNotNull(count, state?.let(KeepStates::lineOf)).joinToString(" · "), clickLabel = "remove from phone") {
            overlay.show(group.title, listOf(MenuAction("remove from phone") { offline.remove(group.key) }))
        }
    }
    for (id in book.alone.sortedBy { book.items[it]?.title?.lowercase() }) {
        val item = book.items[id] ?: continue
        val source = MediaId.decode(id)?.source
        val state = states[id]
        val away = if (source != null && source !in names) awayLine(source) else null
        SettingRow(
            item.title,
            blocked = null,
            line = listOfNotNull(item.subtitle.ifEmpty { null }, away ?: state?.let(KeepStates::lineOf)).joinToString(" · "),
            clickLabel = "remove from phone",
        ) {
            val retry = if (state is KeepState.Failed && away == null) listOf(MenuAction("try keeping again") { item.playable()?.let { offline.keep(listOf(it)) } }) else emptyList()
            overlay.show(item.title, retry + MenuAction("remove from phone") { offline.remove(id) })
        }
    }
}

// Why an item cannot play while its source is away.
private fun awayLine(source: String) =
    if (source == YtMusicSource.NAME) "youtube music is off, so this waits until it is on again" else "its source is not set up, so this cannot play"
