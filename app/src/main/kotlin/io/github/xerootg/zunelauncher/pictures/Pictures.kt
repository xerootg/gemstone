package io.github.xerootg.zunelauncher.pictures

import io.github.xerootg.zunelauncher.sources.Account
import io.github.xerootg.zunelauncher.sources.Sources
import io.github.xerootg.zunelauncher.sources.immich.ImmichSource
import io.github.xerootg.zunelauncher.sources.immich.PictureFolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * The pictures page's side of the app: the Immich account and its source, and the lists of the
 * folders opened lately, so the grid and the viewer opened from it read and page through the same
 * list, and coming back to a folder finds it as it was left. Lists are dropped when the account's
 * source is replaced (signed in again, or out) or read again. Main thread only.
 */
class Pictures(sources: Sources, private val scope: CoroutineScope) {
    /** The Immich account, if there is one. */
    val account: StateFlow<Account?> = sources.accounts.map { accounts -> accounts.firstOrNull { it.kind == Account.IMMICH } }
        .stateIn(scope, SharingStarted.Eagerly, sources.accounts.value.firstOrNull { it.kind == Account.IMMICH })

    /** The account's source, once built; null with no account. */
    val source: StateFlow<ImmichSource?> = combine(account, sources.servers) { account, servers -> account?.let { servers[it.id] as? ImmichSource } }
        .stateIn(scope, SharingStarted.Eagerly, null)

    private class Held(val source: ImmichSource, val revision: Int, val list: PictureList)

    // The lists of the folders opened lately, least recently used dropped first.
    private val lists = object : LinkedHashMap<String, Held>(LISTS, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Held>?) = size > LISTS
    }

    /**
     * The list of [folder] at [source], kept for the screens that show it; read afresh once the
     * source has been read again since (its revision moved on).
     */
    fun list(source: ImmichSource, folder: PictureFolder): PictureList {
        val revision = source.revision.value
        lists[folder.key]?.takeIf { it.source === source && it.revision == revision }?.let { return it.list }
        return PictureList(scope, { source.monthsOf(folder) }, { source.pictures(folder, it) }).also { lists[folder.key] = Held(source, revision, it) }
    }

    private companion object {
        const val LISTS = 8
    }
}
