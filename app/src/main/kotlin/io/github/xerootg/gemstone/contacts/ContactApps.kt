package io.github.xerootg.gemstone.contacts

import android.Manifest
import android.accounts.AccountManager
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.provider.ContactsContract
import android.provider.ContactsContract.Data
import android.provider.ContactsContract.RawContacts
import android.os.UserHandle
import android.util.Log
import io.github.xerootg.gemstone.data.Pin
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The ways messaging apps reach each contact (see [methodsFrom]), read from the contacts the
 * launcher may already read, and opened only on the owner's tap. Nothing about a contact or a
 * row ever reaches the log.
 */
class ContactApps(private val context: Context, private val look: AppLook = PhoneAppLook(context)) {
    /**
     * What the apps' pages last found (see [reach] and [presence]), kept for the launcher's life so
     * the contacts page comes back with its pages in place: a page that starts with fewer would let
     * the pivot forget which one the owner was on.
     */
    @Volatile var reached: Reached = Reached(emptyMap(), emptyMap())

    /** Which contacts each app reaches, and which of its packages are on and which are not. */
    data class Reached(val reach: Map<String, Set<Long>>, val presence: Map<String, AppPresence>)

    private val granted get() = context.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    /** The contact [contactId]'s ways to reach them through apps; empty without access or when the contacts cannot be read. */
    suspend fun of(contactId: Long): List<AppMethod> = withContext(Dispatchers.IO) {
        if (!granted) return@withContext emptyList()
        try {
            methodsFrom(rows(contactId), look)
        } catch (e: Exception) {
            Log.w(TAG, "contact rows unreadable (${e.javaClass.simpleName})")
            emptyList()
        }
    }

    /**
     * The contacts each installed app reaches, by app package (see [reachFrom]); empty without
     * access or when the contacts cannot be read. One pass over the raw contacts and the kinds of
     * row that are not common to all, so it costs the same however many people there are.
     */
    suspend fun reach(): Map<String, Set<Long>> = withContext(Dispatchers.IO) {
        if (!granted) return@withContext emptyMap()
        try {
            val raws = ArrayList<RawRow>()
            ask(RawContacts.CONTENT_URI, arrayOf(RawContacts._ID, RawContacts.CONTACT_ID, RawContacts.ACCOUNT_TYPE), "${RawContacts.DELETED} = 0").use { cursor ->
                // A raw contact not yet joined to a contact has no contact id, and reaches nobody.
                while (cursor.moveToNext()) if (!cursor.isNull(1)) raws += RawRow(cursor.getLong(0), cursor.getLong(1), cursor.getString(2))
            }
            val kinds = ArrayList<Pair<Long, String>>()
            val common = CommonKinds.joinToString(",") { "'$it'" }
            ask(Data.CONTENT_URI, arrayOf(Data.RAW_CONTACT_ID, Data.MIMETYPE), "${Data.MIMETYPE} NOT IN ($common)").use { cursor ->
                while (cursor.moveToNext()) kinds += cursor.getLong(0) to (cursor.getString(1) ?: continue)
            }
            reachFrom(raws, kinds, look)
        } catch (e: Exception) {
            Log.w(TAG, "contacts unreadable (${e.javaClass.simpleName})")
            emptyMap()
        }
    }

    /** Whether [pkg] is on the phone and on, turned off, or not there; asked off the main thread. */
    suspend fun presence(pkg: String): AppPresence = withContext(Dispatchers.IO) { look.presence(pkg) }

    /** Where [pin] stands now, looked up afresh by its contact's lookup key, as the row's number differs from phone to phone. */
    suspend fun find(pin: Pin.Method): MethodState = withContext(Dispatchers.IO) {
        if (!granted) return@withContext methodState(pin, access = false, app = AppPresence.Missing, methods = null)
        try {
            val methods = contactId(pin.lookup)?.let { methodsFrom(rows(it), look) }
            methodState(pin, access = true, app = look.presence(pin.pkg), methods = methods)
        } catch (e: Exception) {
            // Not taken as the contact or row being gone, which would ask the owner to remove a working pin.
            Log.w(TAG, "contact rows unreadable (${e.javaClass.simpleName})")
            MethodState.Unreadable
        }
    }

    /**
     * The pin already standing for [method], one of the contact [contactId]'s [methods], among
     * [pins] (see [pinnedAs]); null when it is not pinned or the contacts cannot be read.
     */
    suspend fun pinFor(method: AppMethod, methods: List<AppMethod>, contactId: Long, pins: List<Pin>): Pin.Method? = withContext(Dispatchers.IO) {
        if (!granted) return@withContext null
        try {
            pinnedAs(method, methods, contactId, pins, ::contactId)
        } catch (e: Exception) {
            Log.w(TAG, "contact lookup failed (${e.javaClass.simpleName})")
            null
        }
    }

    /**
     * Opens [method] in its app, on the owner's tap: the chat, or the call the app starts. False
     * when the app would not take it.
     */
    fun open(method: AppMethod): Boolean = try {
        context.startActivity(openIntent(method.dataId, method.mime, method.pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (e: Exception) {
        Log.w(TAG, "contact method would not open (${e.javaClass.simpleName})")
        false
    }

    // The contact a lookup key names on this phone; the provider follows it through joins and
    // splits. Throws when the contacts cannot be read, which is not the same as no such contact.
    private fun contactId(lookup: String): Long? =
        ask(Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_LOOKUP_URI, lookup), arrayOf(ContactsContract.Contacts._ID))
            .use { if (it.moveToFirst()) it.getLong(0) else null }

    // Each row with the account type of the raw contact it belongs to, which is asked of the raw
    // contacts themselves: whose account added a row is theirs to say. Throws when they cannot be read.
    private fun rows(contactId: Long): List<DataRow> {
        val found = ArrayList<DataRow>()
        val accounts = HashMap<Long, String?>()
        ask(RawContacts.CONTENT_URI, arrayOf(RawContacts._ID, RawContacts.ACCOUNT_TYPE), "${RawContacts.CONTACT_ID} = ?", contactId)
            .use { cursor -> while (cursor.moveToNext()) accounts[cursor.getLong(0)] = cursor.getString(1) }
        ask(Data.CONTENT_URI, arrayOf(Data._ID, Data.MIMETYPE, Data.RAW_CONTACT_ID) + DataColumns, "${Data.CONTACT_ID} = ?", contactId).use { cursor ->
            while (cursor.moveToNext()) {
                val mime = cursor.getString(1) ?: continue
                // Only the text columns: an app may keep a picture or bytes in the last one.
                val columns = DataColumns.withIndex().associate { (i, name) ->
                    name to runCatching { cursor.getString(3 + i) }.getOrNull()
                }
                found += DataRow(cursor.getLong(0), mime, accounts[cursor.getLong(2)], columns)
            }
        }
        return found
    }

    // The resolver answers null, rather than throwing, while it cannot reach the contacts provider
    // (as while it restarts after an update): contacts that cannot be read, not no contacts.
    private fun ask(uri: Uri, projection: Array<String>, selection: String? = null, contactId: Long? = null): Cursor =
        context.contentResolver.query(uri, projection, selection, contactId?.let { arrayOf(it.toString()) }, null)
            ?: throw IllegalStateException("contacts provider unavailable")

    private companion object {
        const val TAG = "ContactApps"

        // The general columns a row's words can be declared in.
        val DataColumns = (1..14).map { "data$it" }.toTypedArray()
    }
}

/**
 * [AppLook] as the phone answers it: accounts' owners, apps' names and contacts descriptions, and
 * which screen opens a row. Home looks up every pinned way to reach someone each time it comes
 * back to the front, so the slow answers are kept: which app owns which accounts until any app
 * comes, goes or changes, and an app's contacts description and screens until it is updated.
 */
class PhoneAppLook(private val context: Context) : AppLook {
    private val packages = context.packageManager

    @Volatile private var owners: Map<String, String>? = null

    // By app and the time it was last updated, so an update is never answered from before it.
    private val described = ConcurrentHashMap<String, Map<String, DataKind>>()
    private val screens = ConcurrentHashMap<String, Screen>()

    init {
        context.getSystemService(LauncherApps::class.java).registerCallback(object : LauncherApps.Callback() {
            override fun onPackageRemoved(packageName: String, user: UserHandle) = forget()
            override fun onPackageAdded(packageName: String, user: UserHandle) = forget()
            override fun onPackageChanged(packageName: String, user: UserHandle) = forget()
            override fun onPackagesAvailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = forget()
            override fun onPackagesUnavailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = forget()
        })
    }

    private fun forget() {
        owners = null
        described.clear()
        screens.clear()
    }

    override fun ownerOf(accountType: String): String? {
        val known = owners ?: try {
            AccountManager.get(context).authenticatorTypes.associate { it.type to it.packageName }.also { owners = it }
        } catch (e: Exception) {
            return null
        }
        return known[accountType]
    }

    override fun presence(pkg: String) = try {
        if (packages.getApplicationInfo(pkg, 0).enabled) AppPresence.Ready else AppPresence.Off
    } catch (e: PackageManager.NameNotFoundException) {
        AppPresence.Missing
    }

    override fun appName(pkg: String): String? = try {
        packages.getApplicationLabel(packages.getApplicationInfo(pkg, 0)).toString()
    } catch (e: PackageManager.NameNotFoundException) {
        null
    }

    // An app describes its rows in the metadata of its sync service; newer apps may use the
    // alternate name.
    override fun kinds(pkg: String): Map<String, DataKind> {
        val key = versioned(pkg) ?: return emptyMap()
        described[key]?.let { return it }
        return try {
            packages.queryIntentServices(Intent(SYNC_ADAPTER).setPackage(pkg), PackageManager.GET_META_DATA)
                .flatMap { found ->
                    Structures.mapNotNull { name -> found.serviceInfo.loadXmlMetaData(packages, name)?.use { readKinds(it).values } }.flatten()
                }
                .associateBy { it.mime }
                .also { described[key] = it }
        } catch (e: Exception) {
            Log.w("ContactApps", "contacts description unreadable (${e.javaClass.simpleName})")
            emptyMap()
        }
    }

    // A row's screen depends on its app and kind, not on which row it is.
    override fun opens(intent: Intent): Opens {
        val pkg = intent.`package` ?: return Opens.No
        val key = versioned(pkg)?.let { "$it|${intent.type}" }
        val screen = key?.let(screens::get) ?: Screen(packages.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo)
            .also { if (key != null) screens[key] = it }
        val found = screen.info ?: return Opens.No
        val needs = found.permission ?: return Opens.Yes
        return if (context.checkSelfPermission(needs) == PackageManager.PERMISSION_GRANTED) Opens.Yes else Opens.NeedsPermission(needs)
    }

    private fun versioned(pkg: String): String? = try {
        "$pkg@${packages.getPackageInfo(pkg, 0).lastUpdateTime}"
    } catch (e: PackageManager.NameNotFoundException) {
        null
    }

    /** The screen that opens an app's kind of row, or none; kept as a value, as none is an answer too. */
    private class Screen(val info: ActivityInfo?)

    private companion object {
        const val SYNC_ADAPTER = "android.content.SyncAdapter"
        val Structures = listOf("android.provider.CONTACTS_STRUCTURE", "android.provider.ALTERNATE_CONTACTS_STRUCTURE")
    }
}
