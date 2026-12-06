package io.github.xerootg.zunelauncher.offline

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import io.github.xerootg.zunelauncher.media.MediaId
import io.github.xerootg.zunelauncher.media.Playable
import io.github.xerootg.zunelauncher.ui.MenuAction
import io.github.xerootg.zunelauncher.ui.ToolbarAction
import io.github.xerootg.zunelauncher.ui.ZuneIcon

/** Why something cannot be kept: it is the phone's own already. */
private const val OnPhone = "already on this phone"

private const val Keep = "keep offline"
private const val Remove = "remove from phone"

/** Whether [item] is audio that loads from a source over the network, the only kind that is kept. */
internal fun keepable(item: Playable) = OfflineRules.keepable(item.id) && OfflineRules.keyFor(item.uri) != null

/**
 * The hold menu's entries for keeping one song, book or episode: keep it, or remove it once kept
 * (and try again after a failure). The phone's own items show the entry greyed, saying why.
 */
fun Offline.itemEntries(item: Playable): List<MenuAction> {
    if (!keepable(item)) return listOf(MenuAction(Keep, blocked = OnPhone) {})
    val id = item.id.encoded
    if (!kept.value.isKept(id)) return listOf(MenuAction(Keep) { keep(listOf(item)) })
    val remove = MenuAction(Remove) { remove(id) }
    return if (states.value[id] is KeepState.Failed) listOf(MenuAction("try keeping again") { keep(listOf(item)) }, remove) else listOf(remove)
}

/**
 * The hold menu's entry for keeping a whole album, playlist or podcast as [group], its [items]
 * as they are listed now; once kept, removing it. Greyed, saying why, when none of it can be kept.
 */
fun Offline.groupEntries(group: KeptGroup, items: List<Playable>): List<MenuAction> {
    if (group.key in kept.value.groups) return listOf(MenuAction(Remove) { remove(group.key) })
    val keepable = items.filter(::keepable)
    return listOf(MenuAction(Keep, blocked = if (keepable.isEmpty()) OnPhone else null) { keep(keepable, group) })
}

/**
 * The toolbar button for keeping a group, or one item when [group] is null: keep, then remove
 * once kept. [items] are what it holds as listed now; greyed while none of them can be kept.
 */
@Composable
fun Offline.keepButton(group: KeptGroup?, items: List<Playable>): ToolbarAction {
    val book by kept.collectAsState()
    val key = group?.key ?: items.singleOrNull()?.id?.encoded
    val isKept = key != null && (if (group != null) key in book.groups else book.isKept(key))
    if (key != null && isKept) return ToolbarAction(ZuneIcon.Remove, Remove) { remove(key) }
    val keepable = items.filter(::keepable)
    return ToolbarAction(ZuneIcon.Install, if (keepable.isEmpty() && items.isNotEmpty()) "$Keep: $OnPhone" else Keep, enabled = keepable.isNotEmpty()) {
        keep(keepable, group)
    }
}

/** Whether an item is wholly on the phone, for the quiet mark on its row; follows downloads as they finish. */
@Composable
fun Offline.rememberOnPhone(): (MediaId) -> Boolean {
    val now by states.collectAsState()
    return { now[it.encoded] == KeepState.Kept }
}
