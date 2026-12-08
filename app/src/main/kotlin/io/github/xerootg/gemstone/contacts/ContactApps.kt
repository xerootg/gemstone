package io.github.xerootg.gemstone.contacts

import android.Manifest
import android.accounts.AccountManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import android.provider.ContactsContract.Data
import android.provider.ContactsContract.RawContacts
import android.util.Log
import io.github.xerootg.gemstone.data.Pin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The ways messaging apps reach each contact (see [methodsFrom]), read from the contacts the
 * launcher may already read, and opened only on the owner's tap. Nothing about a contact or a
 * row ever reaches the log.
 */
class ContactApps(private val context: Context, private val look: AppLook = PhoneAppLook(context)) {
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
        context.contentResolver.query(
            Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_LOOKUP_URI, lookup),
            arrayOf(ContactsContract.Contacts._ID),
            null,
            null,
            null,
        )?.use { if (it.moveToFirst()) it.getLong(0) else null }

    // Each row with the account type of the raw contact it belongs to, which is asked of the raw
    // contacts themselves: whose account added a row is theirs to say. Throws when they cannot be read.
    private fun rows(contactId: Long): List<DataRow> {
        val found = ArrayList<DataRow>()
        val resolver = context.contentResolver
        val accounts = HashMap<Long, String?>()
        resolver.query(
            RawContacts.CONTENT_URI,
            arrayOf(RawContacts._ID, RawContacts.ACCOUNT_TYPE),
            "${RawContacts.CONTACT_ID} = ?",
            arrayOf(contactId.toString()),
            null,
        )?.use { cursor -> while (cursor.moveToNext()) accounts[cursor.getLong(0)] = cursor.getString(1) }
        resolver.query(
            Data.CONTENT_URI,
            arrayOf(Data._ID, Data.MIMETYPE, Data.RAW_CONTACT_ID) + DataColumns,
            "${Data.CONTACT_ID} = ?",
            arrayOf(contactId.toString()),
            null,
        )?.use { cursor ->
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

    private companion object {
        const val TAG = "ContactApps"

        // The general columns a row's words can be declared in.
        val DataColumns = (1..14).map { "data$it" }.toTypedArray()
    }
}

/** [AppLook] as the phone answers it: accounts' owners, apps' names and contacts descriptions, and which screen opens a row. */
class PhoneAppLook(private val context: Context) : AppLook {
    private val packages = context.packageManager

    override fun ownerOf(accountType: String): String? = try {
        AccountManager.get(context).authenticatorTypes.firstOrNull { it.type == accountType }?.packageName
    } catch (e: Exception) {
        null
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
    override fun kinds(pkg: String): Map<String, DataKind> = try {
        packages.queryIntentServices(Intent(SYNC_ADAPTER).setPackage(pkg), PackageManager.GET_META_DATA)
            .flatMap { found ->
                Structures.mapNotNull { name -> found.serviceInfo.loadXmlMetaData(packages, name)?.use { readKinds(it).values } }.flatten()
            }
            .associateBy { it.mime }
    } catch (e: Exception) {
        Log.w("ContactApps", "contacts description unreadable (${e.javaClass.simpleName})")
        emptyMap()
    }

    override fun opens(intent: Intent): Opens {
        val screen = packages.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo ?: return Opens.No
        val needs = screen.permission ?: return Opens.Yes
        return if (context.checkSelfPermission(needs) == PackageManager.PERMISSION_GRANTED) Opens.Yes else Opens.NeedsPermission(needs)
    }

    private companion object {
        const val SYNC_ADAPTER = "android.content.SyncAdapter"
        val Structures = listOf("android.provider.CONTACTS_STRUCTURE", "android.provider.ALTERNATE_CONTACTS_STRUCTURE")
    }
}
