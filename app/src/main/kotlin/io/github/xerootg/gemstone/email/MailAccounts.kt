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
 * The mail accounts, in the owner's order. Accounts the notifications name are added by
 * themselves; the owner adds others, renames, hides, moves and removes them. One removed is not
 * added again by itself, only by hand. Kept in plain beside the other settings, so they go into
 * the settings export: they hold account names and addresses, never a password or any mail.
 */
class MailAccounts(private val values: KeyValues, private val newId: () -> String = { UUID.randomUUID().toString() }) {
    private val _accounts = MutableStateFlow(read())
    val accounts: StateFlow<List<MailAccount>> = _accounts

    // Each as "package|account key", so a removed account is told apart by app and name alone.
    private var removed: Set<String> = values.get(KEY_REMOVED)?.split('\n')?.filterTo(HashSet()) { it.isNotEmpty() }.orEmpty()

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
     * Adds the account [match] in [pkg] by hand, shown as [name], or, when it is already here,
     * gives it that name and [accountId] and shows it again. Returns the account.
     */
    @Synchronized
    fun add(pkg: String, name: String, match: String, accountId: String? = null): MailAccount {
        val key = accountKey(match)
        unremove(pkg, key)
        val existing = _accounts.value.firstOrNull { it.pkg == pkg && key != null && it.key == key }
        val shown = name.trim().ifEmpty { match.trim() }
        if (existing != null) {
            val changed = existing.copy(name = shown, accountId = accountId ?: existing.accountId, hidden = false)
            write(_accounts.value.map { if (it.id == existing.id) changed else it })
            return changed
        }
        val account = MailAccount(newId(), pkg, shown, match.trim(), accountId)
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

    private fun unremove(pkg: String, key: String?) {
        val entry = removedKey(pkg, key ?: return)
        if (entry !in removed) return
        removed = removed - entry
        values.put(KEY_REMOVED, removed.sorted().joinToString("\n").takeIf { removed.isNotEmpty() })
    }

    private fun removedKey(pkg: String, key: String) = "$pkg|$key"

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
        private val json = Json { ignoreUnknownKeys = true }
    }
}
