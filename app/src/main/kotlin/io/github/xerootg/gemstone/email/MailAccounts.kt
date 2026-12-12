package io.github.xerootg.gemstone.email

import io.github.xerootg.gemstone.sources.KeyValues
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.util.UUID

/**
 * One mail account on the email page: the app [pkg] it lives in, the [name] the owner sees, and
 * [match], the account as the app itself names it (an address, or the account's name in K-9 and
 * Thunderbird), which its notifications are matched by. [accountId] is the id K-9 or Thunderbird
 * handed over through its shortcut list, and opens that account. A [hidden] account stays saved
 * but leaves the page and home's count.
 */
@Serializable
data class MailAccount(
    val id: String,
    val pkg: String,
    val name: String,
    val match: String,
    val accountId: String? = null,
    val hidden: Boolean = false,
) {
    val app: MailApp get() = MailApp.of(pkg)
    val key: String? get() = accountKey(match)
}

/**
 * The mail accounts, in the owner's order, with the page's app groups' order and which are
 * folded. Accounts the notifications name are added by themselves; the owner adds others,
 * renames, hides, moves and removes them. One removed is not
 * added again by itself, only by hand. Kept in plain beside the other settings, so they go into
 * the settings export: they hold account names and addresses, never a password or any mail.
 */
class MailAccounts(private val values: KeyValues, private val newId: () -> String = { UUID.randomUUID().toString() }) {
    private val _accounts = MutableStateFlow(read())
    val accounts: StateFlow<List<MailAccount>> = _accounts

    private val _appOrder = MutableStateFlow(lines(values.get(KEY_APP_ORDER)))

    /** The app groups' order as the owner set it, by package; [appOrder] places the page's apps by it. */
    val appOrder: StateFlow<List<String>> = _appOrder

    private val _folded = MutableStateFlow(lines(values.get(KEY_FOLDED)).toSet())

    /** The app groups folded on the page, by package. */
    val folded: StateFlow<Set<String>> = _folded

    // Each as "package|account key", so a removed account is told apart by app and name alone.
    private var removed: Set<String> = lines(values.get(KEY_REMOVED)).toSet()

    /** Adds every account in [found] (package, name as the app gives it) not already here and not removed. */
    @Synchronized
    fun discover(found: List<Pair<String, String>>) {
        var list = _accounts.value
        for ((pkg, name) in found) {
            val key = accountKey(name) ?: continue
            if (list.any { it.pkg == pkg && it.key == key } || removedKey(pkg, key) in removed) continue
            list = list + MailAccount(newId(), pkg, name.trim(), name.trim())
        }
        if (list != _accounts.value) write(list)
    }

    /**
     * Adds the account [match] in [pkg], shown as [name], or as [match] when no name is given. When
     * it is already here it is shown again and given [accountId]; it takes [name] only when one is
     * given, so an app's own name for it never replaces one the owner chose. Returns the account.
     */
    @Synchronized
    fun add(pkg: String, name: String?, match: String, accountId: String? = null): MailAccount {
        val key = accountKey(match)
        unremove(pkg, key)
        val existing = _accounts.value.firstOrNull { it.pkg == pkg && key != null && it.key == key }
        val given = name?.trim()?.takeIf { it.isNotEmpty() }
        if (existing != null) {
            val changed = existing.copy(name = given ?: existing.name, accountId = accountId ?: existing.accountId, hidden = false)
            write(_accounts.value.map { if (it.id == existing.id) changed else it })
            return changed
        }
        val account = MailAccount(newId(), pkg, given ?: match.trim(), match.trim(), accountId)
        write(_accounts.value + account)
        return account
    }

    @Synchronized
    fun rename(id: String, name: String) {
        val shown = name.trim()
        write(_accounts.value.map { if (it.id == id) it.copy(name = shown.ifEmpty { it.match }) else it })
    }

    @Synchronized
    fun setHidden(id: String, hidden: Boolean) = write(_accounts.value.map { if (it.id == id) it.copy(hidden = hidden) else it })

    /**
     * Moves the account [id] [by] steps among the accounts of its own app, up when negative, since
     * the page lists each app's accounts together; it stops at either end.
     */
    @Synchronized
    fun move(id: String, by: Int) {
        val list = _accounts.value.toMutableList()
        val from = list.indexOfFirst { it.id == id }
        if (from < 0 || by == 0) return
        val sameApp = list.indices.filter { list[it].pkg == list[from].pkg }
        val at = sameApp.indexOf(from)
        val target = sameApp.getOrNull((at + by).coerceIn(0, sameApp.lastIndex)) ?: return
        if (target == from) return
        list.add(target, list.removeAt(from))
        write(list)
    }

    /** Removes the account [id]; the notifications naming it no longer add it back. */
    @Synchronized
    fun remove(id: String) {
        val gone = _accounts.value.firstOrNull { it.id == id } ?: return
        gone.key?.let { key ->
            removed = removed + removedKey(gone.pkg, key)
            values.put(KEY_REMOVED, removed.sorted().joinToString("\n"))
        }
        write(_accounts.value.filter { it.id != id })
    }

    /**
     * Moves the app group [pkg] [by] places among the groups [onPage], in the order they show now,
     * held at either end. Apps not on the page keep their saved places after those shown.
     */
    @Synchronized
    fun moveApp(onPage: List<String>, pkg: String, by: Int) {
        val from = onPage.indexOf(pkg)
        if (from < 0 || by == 0) return
        val moved = onPage.toMutableList().apply { add((from + by).coerceIn(0, lastIndex), removeAt(from)) }
        val order = moved + _appOrder.value.filter { it !in moved }
        values.put(KEY_APP_ORDER, order.joinToString("\n"))
        _appOrder.value = order
    }

    /** Folds the app group [pkg] if it was open, opens it if it was folded. */
    @Synchronized
    fun toggleFolded(pkg: String) {
        val folded = if (pkg in _folded.value) _folded.value - pkg else _folded.value + pkg
        values.put(KEY_FOLDED, folded.sorted().joinToString("\n").takeIf { folded.isNotEmpty() })
        _folded.value = folded
    }

    private fun unremove(pkg: String, key: String?) {
        val entry = removedKey(pkg, key ?: return)
        if (entry !in removed) return
        removed = removed - entry
        values.put(KEY_REMOVED, removed.sorted().joinToString("\n").takeIf { removed.isNotEmpty() })
    }

    private fun removedKey(pkg: String, key: String) = "$pkg|$key"

    private fun lines(stored: String?): List<String> = stored?.split('\n')?.filter { it.isNotEmpty() }.orEmpty()

    // A list that cannot be read, as one from a later version in another shape, reads as none;
    // the next change replaces it.
    private fun read(): List<MailAccount> = values.get(KEY)?.let {
        runCatching { json.decodeFromString(ListSerializer(MailAccount.serializer()), it) }.getOrNull()
    }.orEmpty()

    private fun write(list: List<MailAccount>) {
        values.put(KEY, json.encodeToString(ListSerializer(MailAccount.serializer()), list))
        _accounts.value = list
    }

    companion object {
        /** The preference the accounts are kept under, as a JSON list. */
        const val KEY = "mailAccounts"

        /** The accounts removed, one "package|account" a line, so they are not found again. */
        const val KEY_REMOVED = "mailAccountsRemoved"
        /** The app groups' order, one package a line. */
        const val KEY_APP_ORDER = "mailAppOrder"

        /** The app groups folded, one package a line. */
        const val KEY_FOLDED = "mailAppsFolded"
        private val json = Json { ignoreUnknownKeys = true }
    }
}

/**
 * The page's apps [byDefault] placed by the owner's [saved] order: those it names first, in its
 * order, then each it leaves out just after the app it follows by default, so an app that joins
 * later turns up where it would by default rather than at the end.
 */
fun appOrder(saved: List<String>, byDefault: List<String>): List<String> {
    val order = saved.filter { it in byDefault }.distinct().toMutableList()
    for ((index, pkg) in byDefault.withIndex()) {
        if (pkg in order) continue
        val after = byDefault.take(index).lastOrNull { it in order }
        order.add(if (after == null) 0 else order.indexOf(after) + 1, pkg)
    }
    return order
}
