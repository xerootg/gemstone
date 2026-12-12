package io.github.xerootg.gemstone.email

import io.github.xerootg.gemstone.sources.KeyValues
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.util.UUID

/**
 * One mail account on the email page: the app [pkg] it lives in, the [name] the owner sees, and
 * [match], the account as the app itself names it (an address, or the account's name in K-9 and
 * Thunderbird). The account is kept by its identity in the app, [ref], never by either name, so
 * two accounts sharing a name stay apart and a renamed one stays one row. [accountRef] is that
 * identity in K-9 and Thunderbird, the account's id there, and [accountId] the same id once the
 * owner picked the account from the app's shortcut list, which opens it and writes from it. Both
 * belong to the app as set up on this phone, so they are kept apart from the rest (see
 * [MailAccounts.KEY_IDS]). A [hidden] account stays saved but leaves the page and home's count.
 * [named] is whether the owner chose [name], so a rename in the app never replaces it; null for an
 * account kept before that was saved, whose name counts as chosen when it is not [match].
 */
@Serializable
data class MailAccount(
    val id: String,
    val pkg: String,
    val name: String,
    val match: String,
    @Transient val accountId: String? = null,
    val hidden: Boolean = false,
    @Transient val accountRef: String? = null,
    val named: Boolean? = null,
) {
    val app: MailApp get() = MailApp.of(pkg)

    /** Whether the owner chose the shown name, rather than taking the app's. */
    val nameChosen: Boolean get() = named ?: (name != match)

    /** The account's name as its app gives it, compared as [accountKey] does. */
    val key: String? get() = accountKey(match)

    /**
     * The account's identity in its app: its id in K-9 and Thunderbird, its address in Gmail and
     * Proton Mail. Null for an account told only by its name: in an app the page knows nothing
     * about, or in K-9 or Thunderbird until the page has seen its id; the row's own [id] is then
     * its key, made when it was added.
     */
    val ref: String? get() = when (app.identifiedBy) {
        MailApp.Identity.AccountId -> accountRef ?: accountId
        MailApp.Identity.Address -> key
        MailApp.Identity.Name -> null
    }
}

/**
 * The mail accounts, in the owner's order, with the page's app groups' order and which are
 * folded. Accounts the notifications name are added by themselves; the owner adds others,
 * renames, hides, moves and removes them. One removed is not added again by itself, only by
 * hand. Kept in plain beside the other settings, so they go into the settings export and the
 * phone's backup: they hold account names and addresses, never a password or any mail. The apps'
 * ids ([KEY_IDS], [KEY_REFS]) are kept in [ids], a store of their own that neither the export nor
 * the phone's backup carries.
 */
class MailAccounts(
    private val values: KeyValues,
    private val ids: KeyValues,
    private val newId: () -> String = { UUID.randomUUID().toString() },
) {
    // Each as "package|account": the identity, or the name for one told by name alone.
    private var removed: Set<String> = lines(values.get(KEY_REMOVED)).toSet()

    // The same for the apps' ids, kept with them.
    private var removedRefs: Set<String> = lines(ids.get(KEY_REMOVED)).toSet()

    // Whether [read] found accounts kept before they were kept by identity, to write back. Set
    // before the accounts are read, as properties are set up in this order.
    private var migrated = false

    private val _accounts = MutableStateFlow(read())
    val accounts: StateFlow<List<MailAccount>> = _accounts

    private val _appOrder = MutableStateFlow(lines(values.get(KEY_APP_ORDER)))

    /** The app groups' order as the owner set it, by package; [appOrder] places the page's apps by it. */
    val appOrder: StateFlow<List<String>> = _appOrder

    private val _folded = MutableStateFlow(lines(values.get(KEY_FOLDED)).toSet())

    /** The app groups folded on the page, by package. */
    val folded: StateFlow<Set<String>> = _folded

    init {
        // Accounts kept before they were kept by identity are written back once in the new shape.
        if (migrated) write(_accounts.value)
    }

    /**
     * Adds every account in [found] not already here and not removed. One already here by identity
     * follows a rename in its app; one here told only by its name is tied to the identity found
     * for that name, rather than added twice, but only when exactly one such row has that name:
     * with more, which is which cannot be told, so none is tied and none added.
     */
    @Synchronized
    fun discover(found: List<FoundAccount>) {
        var list = _accounts.value
        for (each in found) {
            val key = accountKey(each.name) ?: continue
            val kind = MailApp.of(each.pkg).identifiedBy
            val ref = when (kind) {
                MailApp.Identity.AccountId -> each.ref?.takeIf(::isAccountId)
                MailApp.Identity.Address -> key
                MailApp.Identity.Name -> null
            }
            if (ref == null) {
                if (list.any { it.pkg == each.pkg && it.key == key } || removedKey(each.pkg, key) in removed) continue
                list = list + MailAccount(newId(), each.pkg, each.name.trim(), each.name.trim())
                continue
            }
            val same = list.firstOrNull { it.pkg == each.pkg && it.ref == ref }
            if (same != null) {
                val renamed = followRename(same, each.name)
                if (renamed != same) list = list.map { if (it.id == same.id) renamed else it }
                continue
            }
            if (isRemoved(each.pkg, ref, key, kind)) continue
            val looseRows = if (kind == MailApp.Identity.AccountId) list.filter { it.pkg == each.pkg && it.ref == null && it.key == key } else emptyList()
            if (looseRows.size > 1) continue
            val loose = looseRows.singleOrNull()
            list = if (loose != null) {
                list.map { if (it.id == loose.id) it.copy(accountRef = ref) else it }
            } else {
                list + MailAccount(newId(), each.pkg, each.name.trim(), each.name.trim(), accountRef = ref.takeIf { kind == MailApp.Identity.AccountId })
            }
        }
        if (list != _accounts.value) write(list)
    }

    /**
     * Adds the account [match] in [pkg], shown as [name], or as [match] when no name is given, with
     * [accountId] when it was picked from the app's shortcut list. An account already here by
     * identity (by [accountId] in K-9 and Thunderbird, by address in Gmail and Proton Mail) is
     * shown again and updated rather than added twice; one told only by its name is tied to
     * [accountId] when it is the only such row named [match], and with more a new row is added
     * rather than tying the id to a row that may be another account. It takes [name] only when one is given, so an app's own
     * name for it never replaces one the owner chose. Returns the account.
     */
    @Synchronized
    fun add(pkg: String, name: String?, match: String, accountId: String? = null): MailAccount {
        val key = accountKey(match)
        val kind = MailApp.of(pkg).identifiedBy
        val id = accountId?.trim()?.takeIf { it.isNotEmpty() && kind == MailApp.Identity.AccountId }
        val ref = when (kind) {
            MailApp.Identity.AccountId -> id
            MailApp.Identity.Address -> key
            MailApp.Identity.Name -> null
        }
        unremove(pkg, key, ref)
        val own = _accounts.value.filter { it.pkg == pkg }
        val byName = own.filter { key != null && it.key == key }
        val existing = when {
            ref != null -> own.firstOrNull { it.ref == ref } ?: byName.filter { it.ref == null }.singleOrNull()
            else -> byName.firstOrNull { it.ref == null } ?: byName.singleOrNull()
        }
        val given = name?.trim()?.takeIf { it.isNotEmpty() }
        if (existing != null) {
            val followed = followRename(existing, match)
            val changed = followed.copy(
                name = given ?: followed.name,
                named = if (given != null) true else followed.named,
                accountId = id ?: existing.accountId,
                accountRef = id ?: existing.accountRef,
                hidden = false,
            )
            write(_accounts.value.map { if (it.id == existing.id) changed else it })
            return changed
        }
        val account = MailAccount(newId(), pkg, given ?: match.trim(), match.trim(), id, accountRef = id, named = given?.let { true })
        write(_accounts.value + account)
        return account
    }

    /**
     * Forgets the ids of every account in the app [pkg], once it is uninstalled: set up again,
     * the app gives its accounts new ids, and an old one would open, or write from, its default
     * account. The accounts stay, told by their names until the app names their new ids.
     */
    @Synchronized
    fun forgetApp(pkg: String) {
        val list = _accounts.value.map { if (it.pkg == pkg) it.copy(accountId = null, accountRef = null) else it }
        val refs = removedRefs.filterTo(HashSet()) { !it.startsWith("$pkg|") }
        if (refs != removedRefs) {
            removedRefs = refs
            ids.put(KEY_REMOVED, refs.sorted().joinToString("\n").takeIf { refs.isNotEmpty() })
        }
        if (list != _accounts.value) write(list)
    }

    // The app's new name [appName] for [account], taken when it is really another name, not the
    // same in other letters; the owner's name follows it only where the owner never chose one.
    private fun followRename(account: MailAccount, appName: String): MailAccount {
        val trimmed = appName.trim()
        if (trimmed.isEmpty() || accountKey(trimmed) == account.key) return account
        return account.copy(match = trimmed, name = if (account.nameChosen) account.name else trimmed)
    }

    private fun isRemoved(pkg: String, ref: String, key: String, kind: MailApp.Identity): Boolean = when (kind) {
        // A K-9 or Thunderbird account removed while it was told by its name stays removed too.
        MailApp.Identity.AccountId -> removedKey(pkg, ref) in removedRefs || removedKey(pkg, key) in removed
        else -> removedKey(pkg, ref) in removed
    }

    @Synchronized
    fun rename(id: String, name: String) {
        val shown = name.trim()
        write(_accounts.value.map { if (it.id == id) it.copy(name = shown.ifEmpty { it.match }, named = shown.isNotEmpty()) else it })
    }

    @Synchronized
    fun setHidden(id: String, hidden: Boolean) = write(_accounts.value.map { if (it.id == id) it.copy(hidden = hidden) else it })

    /**
     * Moves the account [id] [by] steps among the accounts of its own app, up when negative, since
     * the page lists each app's accounts together; it stops at either end. Only the accounts
     * [among] count as steps, so moving past one the page does not show (a hidden one) is never
     * a step that changes nothing visible.
     */
    @Synchronized
    fun move(id: String, by: Int, among: Collection<String>? = null) {
        val list = _accounts.value.toMutableList()
        val from = list.indexOfFirst { it.id == id }
        if (from < 0 || by == 0) return
        val sameApp = list.indices.filter { list[it].pkg == list[from].pkg && (it == from || among == null || list[it].id in among) }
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
        val ref = gone.ref
        if (ref != null && gone.app.identifiedBy == MailApp.Identity.AccountId) {
            removedRefs = removedRefs + removedKey(gone.pkg, ref)
            ids.put(KEY_REMOVED, removedRefs.sorted().joinToString("\n"))
        } else {
            (ref ?: gone.key)?.let { key ->
                removed = removed + removedKey(gone.pkg, key)
                values.put(KEY_REMOVED, removed.sorted().joinToString("\n"))
            }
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

    private fun unremove(pkg: String, key: String?, ref: String?) {
        val names = listOfNotNull(key, ref).map { removedKey(pkg, it) }
        if (names.any { it in removed }) {
            removed = removed - names.toSet()
            values.put(KEY_REMOVED, removed.sorted().joinToString("\n").takeIf { removed.isNotEmpty() })
        }
        val entry = ref?.let { removedKey(pkg, it) }
        if (entry != null && entry in removedRefs) {
            removedRefs = removedRefs - entry
            ids.put(KEY_REMOVED, removedRefs.sorted().joinToString("\n").takeIf { removedRefs.isNotEmpty() })
        }
    }

    private fun removedKey(pkg: String, key: String) = "$pkg|$key"

    private fun lines(stored: String?): List<String> = stored?.split('\n')?.filter { it.isNotEmpty() }.orEmpty()

    // A list that cannot be read, as one from a later version in another shape, reads as none;
    // the next change replaces it. The apps' ids join from their own keys; one whose account is
    // not in the list (as after an import brought other accounts) is dropped on the next write.
    // Accounts kept before identities were: a K-9 or Thunderbird account picked from the app's
    // shortcut list takes that id as its identity; one never picked is told by its name until
    // the app's notifications name its id. Gmail's and Proton Mail's are their addresses already.
    private fun read(): List<MailAccount> {
        val list = values.get(KEY)?.let {
            runCatching { json.decodeFromString(ListSerializer(MailAccount.serializer()), it) }.getOrNull()
        }.orEmpty()
        val byAccount = map(ids.get(KEY_IDS))
        val refs = map(ids.get(KEY_REFS))
        return list.map { account ->
            val id = byAccount[account.id]
            val ref = refs[account.id] ?: id?.also { migrated = true }
            account.copy(accountId = id, accountRef = ref.takeIf { account.app.identifiedBy == MailApp.Identity.AccountId })
        }
    }

    private fun map(stored: String?): Map<String, String> =
        stored?.let { runCatching { json.decodeFromString(idsSerializer, it) }.getOrNull() }.orEmpty()

    private fun write(list: List<MailAccount>) {
        values.put(KEY, json.encodeToString(ListSerializer(MailAccount.serializer()), list))
        val byAccount = list.mapNotNull { account -> account.accountId?.let { account.id to it } }.toMap()
        ids.put(KEY_IDS, byAccount.takeIf { it.isNotEmpty() }?.let { json.encodeToString(idsSerializer, it) })
        val refs = list.mapNotNull { account -> account.accountRef?.let { account.id to it } }.toMap()
        ids.put(KEY_REFS, refs.takeIf { it.isNotEmpty() }?.let { json.encodeToString(idsSerializer, it) })
        _accounts.value = list
    }

    companion object {
        /** The preference the accounts are kept under, as a JSON list. */
        const val KEY = "mailAccounts"

        /**
         * The ids K-9 and Thunderbird handed over, by account, as a JSON object. They belong to the
         * apps as set up on this phone, so they stay out of the export and the phone's backup: on
         * another phone, or after the app is set up again, an old id would open, or write from,
         * its default account instead. Imported or restored accounts are picked again from the
         * app's shortcut list.
         */
        const val KEY_IDS = "mailAccountIds"

        /**
         * The identity of each K-9 and Thunderbird account, its id in the app, by account, as a
         * JSON object; kept with [KEY_IDS] and out of the export and backup for the same reason.
         * In that store, [KEY_REMOVED] holds the ids of those removed.
         */
        const val KEY_REFS = "mailAccountRefs"

        /**
         * The accounts removed, one "package|account" a line, so they are not found again: by
         * address or name with the settings, by the app's id in the ids' own store.
         */
        const val KEY_REMOVED = "mailAccountsRemoved"
        /** The app groups' order, one package a line. */
        const val KEY_APP_ORDER = "mailAppOrder"

        /** The app groups folded, one package a line. */
        const val KEY_FOLDED = "mailAppsFolded"
        private val json = Json { ignoreUnknownKeys = true }
        private val idsSerializer = MapSerializer(String.serializer(), String.serializer())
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
