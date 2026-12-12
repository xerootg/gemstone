package io.github.xerootg.gemstone.settings

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.LocalActivity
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
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.media.MediaId
import io.github.xerootg.gemstone.offline.KeepService
import io.github.xerootg.gemstone.offline.KeepState
import io.github.xerootg.gemstone.offline.KeepStates
import io.github.xerootg.gemstone.offline.KeptBook
import io.github.xerootg.gemstone.offline.Offline
import io.github.xerootg.gemstone.offline.OfflineRules
import io.github.xerootg.gemstone.offline.OfflineUsage
import io.github.xerootg.gemstone.offline.keptGroupEntries
import io.github.xerootg.gemstone.sources.ytmusic.YtMusicSource
import io.github.xerootg.gemstone.ui.LocalOverlay
import io.github.xerootg.gemstone.ui.MenuAction
import io.github.xerootg.gemstone.ui.GemText
import io.github.xerootg.gemstone.ui.GemType
import io.github.xerootg.gemstone.ui.hangFrom
import io.github.xerootg.gemstone.ui.gemUnits
import io.github.xerootg.gemstone.ui.Explain
import io.github.xerootg.gemstone.ui.GroupGap
import io.github.xerootg.gemstone.ui.Heading
import kotlinx.coroutines.delay
import io.github.xerootg.gemstone.ui.SettingRow

/** How often the room taken is read again while the page is open, so it follows downloads and playing. */
private const val UsageEveryMs = 2_000L

/**
 * The storage page: how much room offline listening takes, as plain lines; the cache's size,
 * whether keeping may use mobile data, clearing the cache, the download notification, then every
 * kept album, podcast and item with how it is doing. A tap on one offers to remove it.
 */
@Composable
internal fun ColumnScope.StorageSettings(app: GemApp) {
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

    Facts(usage)
    Explain("what you play from a server or a catalogue is cached on the phone as it plays, so playing it again needs no connection. what you keep offline stays until you remove it.", top = FactGroupGap)

    Heading("cache size", gap = GroupGap)
    Explain("the most the cache holds. kept items do not count, and are never cleared to make room.", top = 4f)
    Choices(OfflineRules.CacheSizes.map { Choice(OfflineRules.sizeWords(it), it) }, cacheBytes, offline.settings::chooseCacheBytes, spoken = "cache size")
    SettingRow("clear cache", blocked = if (usage?.cachedBytes == 0L) "the cache is empty." else null, clickLabel = "clear the cache; kept items stay") { offline.clearCache() }

    Heading("keeping offline", gap = GroupGap)
    Choices(MobileDataChoices, mobileData, offline.settings::chooseMobileData, spoken = "keeping offline")
    NotificationRow(app)

    Heading("kept offline", gap = GroupGap)
    Kept(offline, book, states, names)
}

/**
 * The room taken, as the information pages show facts: 8 below the page's top, every line in
 * the main style, large, bold and bright, 21 apart, and groups split by a further 16. What
 * offline listening holds (kept, cached) is one group and what is left free the next. Each line
 * is a few words ("1.5 gb kept"), so it stands whole at that size.
 */
@Composable
private fun Facts(usage: OfflineUsage?) {
    Box(Modifier.padding(start = gemUnits(8f), top = gemUnits(8f))) {
        if (usage == null) return@Box
        val (kept, cached, free) = OfflineRules.factLines(usage)
        GemText(kept, GemType.InfoMain, Modifier.hangFrom(0f, GemType.InfoMain))
        GemText(cached, GemType.InfoMain, Modifier.hangFrom(FactRow, GemType.InfoMain))
        GemText(free, GemType.InfoMain, Modifier.hangFrom(2 * FactRow + FactGroupGap, GemType.InfoMain))
    }
}

/** How far apart the facts hang, and the further gap between their groups and after the last. */
private const val FactRow = 21f
private const val FactGroupGap = 16f

/**
 * The download notification needs the owner's yes from Android 13. Asked for here, where keeping
 * offline is set up, rather than at the first keep. When asking can show nothing (refused for
 * good, or the launcher's notifications, or only its download channel, switched off in system
 * settings, as they can be on any version), the row opens the launcher's notification page there instead. Read again each time
 * the launcher comes back, so the row follows what was chosen there.
 */
@Composable
private fun NotificationRow(app: GemApp) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val allowed = readOnResume { downloadNotificationShown(NotificationManagerCompat.from(context)) }
    // The answer is read on coming back, as the question's own screen closes.
    // Kept, and whether it counts as a refusal; see refusedOnce.
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (Build.VERSION.SDK_INT >= 33) {
            val permission = Manifest.permission.POST_NOTIFICATIONS
            app.prefs.noteAnswer(permission, granted, activity?.shouldShowRequestPermissionRationale(permission) == true)
        }
    }
    SettingRow("show download progress", blocked = if (allowed) "already shown in a notification." else null) {
        // Whether the question can still show: not yet allowed, and not refused for good.
        fun canAsk(permission: String) = ContextCompat.checkSelfPermission(context, permission) != PackageManager.PERMISSION_GRANTED &&
            (!app.prefs.hasRefused(permission) || activity?.shouldShowRequestPermissionRationale(permission) == true)
        if (Build.VERSION.SDK_INT >= 33 && canAsk(Manifest.permission.POST_NOTIFICATIONS)) {
            ask.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            context.startActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }
}

// The launcher's notifications on, and the download channel not switched off by itself. Before
// the keep service first runs the channel does not exist yet, and only the first counts.
private fun downloadNotificationShown(notifications: NotificationManagerCompat): Boolean =
    notifications.areNotificationsEnabled() &&
        notifications.getNotificationChannelCompat(KeepService.CHANNEL)?.importance != NotificationManagerCompat.IMPORTANCE_NONE

/**
 * Every kept album, playlist and podcast, then each item kept by itself, with its state. An item
 * whose source has left the library (a catalogue switched off) stays listed, saying so, and can
 * still be removed: it plays again once its source is back.
 */
@Composable
private fun Kept(offline: Offline, book: KeptBook, states: Map<String, KeepState>, names: Set<String>) {
    val overlay = LocalOverlay.current
    if (book.items.isEmpty()) {
        Explain("nothing yet. hold a song, album, book or episode, or use the keep button on its page, and choose keep offline.", top = 4f)
        return
    }
    for (group in book.groups.values.sortedBy { it.title.lowercase() }) {
        val state = offline.groupState(group.key)
        val count = if (group.members.size == 1) "one item" else "${group.members.size} items"
        SettingRow(group.title, detail = listOfNotNull(count, state?.let(KeepStates::lineOf)).joinToString(" · "), clickLabel = "choose what to do") {
            overlay.show(group.title, offline.keptGroupEntries(group.key))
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
            detail = listOfNotNull(item.subtitle.ifEmpty { null }, away ?: state?.let(KeepStates::lineOf)).joinToString(" · ").ifEmpty { null },
            clickLabel = "choose what to do",
        ) {
            val retry = if (state is KeepState.Failed && away == null) listOf(MenuAction("try keeping again") { item.playable()?.let { offline.keep(listOf(it)) } }) else emptyList()
            overlay.show(item.title, retry + MenuAction("remove from phone") { offline.remove(id) })
        }
    }
}

// Why an item cannot play while its source is away.
private fun awayLine(source: String) =
    if (source == YtMusicSource.NAME) "youtube music is off, so this waits until it is on again" else "its source is not set up, so this cannot play"
