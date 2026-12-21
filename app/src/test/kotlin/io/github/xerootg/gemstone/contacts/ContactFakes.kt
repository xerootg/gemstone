package io.github.xerootg.gemstone.contacts

import android.Manifest
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri

const val SignalPkg = "org.thoughtcrime.securesms"
const val SignalChat = "vnd.android.cursor.item/vnd.org.thoughtcrime.securesms.contact"
const val SignalCall = "vnd.android.cursor.item/vnd.org.thoughtcrime.securesms.call"
const val WhatsAppPkg = "com.whatsapp"
const val WhatsAppChat = "vnd.android.cursor.item/vnd.com.whatsapp.profile"
const val WhatsAppVoice = "vnd.android.cursor.item/vnd.com.whatsapp.voip.call"
const val Phone = "vnd.android.cursor.item/phone_v2"

/**
 * The phone as the rules see it: Signal and WhatsApp own their accounts, Signal's calls take only
 * callers that may place calls (as its manifest says), and a synced account's own rows open nowhere.
 */
class FakeLook(
    private val installed: Set<String> = setOf(SignalPkg, WhatsAppPkg),
    private val kinds: Map<String, Map<String, DataKind>> = emptyMap(),
    private val off: Set<String> = emptySet(),
) : AppLook {
    /** How often each app's contacts description was read. */
    val kindsRead = HashMap<String, Int>()

    override fun ownerOf(accountType: String) = mapOf(SignalPkg to SignalPkg, WhatsAppPkg to WhatsAppPkg, "com.google" to "com.google.android.gms")[accountType]
    override fun presence(pkg: String) = when (pkg) {
        in off -> AppPresence.Off
        in installed -> AppPresence.Ready
        else -> AppPresence.Missing
    }
    override fun appName(pkg: String) = mapOf(SignalPkg to "Signal", WhatsAppPkg to "WhatsApp")[pkg]
    override fun kinds(pkg: String): Map<String, DataKind> {
        kindsRead.merge(pkg, 1, Int::plus)
        return kinds[pkg].orEmpty()
    }
    override fun opens(intent: Intent): Opens = when {
        intent.type == SignalCall -> Opens.NeedsPermission(Manifest.permission.CALL_PHONE)
        intent.`package` == SignalPkg || intent.`package` == WhatsAppPkg -> Opens.Yes
        else -> Opens.No
    }
}

/** One data row of the fake provider: its id, contact, raw contact, account type, kind and columns 2 to 4. */
data class FakeRow(val id: Long, val contact: Long, val raw: Long, val account: String, val mime: String, val data2: String?, val data3: String?, val data4: String? = null)

/**
 * The contacts provider with a handful of rows, answering only the questions the launcher asks:
 * a contact by lookup key, a contact's raw contacts, and a contact's data rows.
 */
class FakeContacts : ContentProvider() {
    override fun onCreate() = true

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, sortOrder: String?): Cursor? {
        check(!failing) { "provider unavailable" }
        if (uri.pathSegments.firstOrNull() in answeringNull) return null
        val path = uri.pathSegments
        return when {
            path.take(2) == listOf("contacts", "lookup") ->
                MatrixCursor(arrayOf("_id")).apply { lookups[path[2]]?.let { addRow(arrayOf(it)) } }
            path.firstOrNull() == "raw_contacts" -> MatrixCursor(projection ?: arrayOf("_id", "account_type")).apply {
                // One contact's raw contacts when asked for one, else everyone's.
                rows.filter { args == null || it.contact.toString() == args.firstOrNull() }.distinctBy { it.raw }.forEach { row ->
                    addRow((projection ?: arrayOf("_id", "account_type")).map { column ->
                        when (column) {
                            "_id" -> row.raw
                            "contact_id" -> row.contact
                            "account_type" -> row.account
                            else -> null
                        }
                    }.toTypedArray())
                }
            }
            path.firstOrNull() == "data" -> MatrixCursor(projection!!).apply {
                rows.filter { args == null || it.contact.toString() == args.firstOrNull() }.forEach { row ->
                    addRow(
                        projection.map { column ->
                            when (column) {
                                "_id" -> row.id
                                "mimetype" -> row.mime
                                "raw_contact_id" -> row.raw
                                "data2" -> row.data2
                                "data3" -> row.data3
                                "data4" -> row.data4
                                else -> null
                            }
                        }.toTypedArray(),
                    )
                }
            }
            else -> MatrixCursor(arrayOf("_id"))
        }
    }

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0

    companion object {
        /** Contact ids by lookup key. */
        val lookups = HashMap<String, Long>()
        val rows = ArrayList<FakeRow>()

        /** Every question fails, as when the provider is being upgraded. */
        var failing = false

        /** The tables asked about ("contacts", "raw_contacts", "data") answered with no cursor at all, as the resolver does while it cannot reach the provider. */
        val answeringNull = HashSet<String>()
    }
}
