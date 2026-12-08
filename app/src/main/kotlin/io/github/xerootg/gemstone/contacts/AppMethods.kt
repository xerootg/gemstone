package io.github.xerootg.gemstone.contacts

import android.Manifest
import android.content.ContentUris
import android.content.Intent
import android.provider.ContactsContract
import io.github.xerootg.gemstone.data.Pin
import org.xmlpull.v1.XmlPullParser

/**
 * One way a messaging app reaches a person, as the app added it to their contact: a chat, a
 * call. [text] is the row's own words ("Message +1 555 0100", "Signal call"); [blocked] says
 * why it cannot be opened from here, or is null when it can.
 */
data class AppMethod(val dataId: Long, val mime: String, val pkg: String, val appName: String, val text: String, val blocked: String?)

/** One of a contact's data rows as the provider gives it: its kind, whose account added it, and its columns by name. */
class DataRow(val id: Long, val mime: String, val accountType: String?, val columns: Map<String, String?>)

/** How an app says its own kind of row is shown, by the column names it declares. */
data class DataKind(val mime: String, val summaryColumn: String?, val detailColumn: String?)

/** Whether an app's own screen opens one of its rows for this launcher. */
sealed interface Opens {
    data object Yes : Opens

    /** Its screen takes only callers holding [permission], which this launcher does not. */
    data class NeedsPermission(val permission: String) : Opens

    data object No : Opens
}

/** What the phone knows about the apps behind contact rows; kept this narrow so the rules can be checked without one. */
interface AppLook {
    /** The installed app that owns accounts of [accountType], or null. */
    fun ownerOf(accountType: String): String?

    fun installed(pkg: String): Boolean

    fun appName(pkg: String): String?

    /** The kinds of row [pkg] declares for contacts, by MIME type. */
    fun kinds(pkg: String): Map<String, DataKind>

    fun opens(intent: Intent): Opens
}

/** The kinds of row every contact can carry, which the contact page shows in its own way or not at all. */
private val CommonKinds = setOf(
    "name", "phone_v2", "email_v2", "photo", "organization", "nickname", "note", "postal-address_v2",
    "group_membership", "website", "im", "sip_address", "contact_event", "relation", "identity",
).mapTo(HashSet()) { "vnd.android.cursor.item/$it" }

/** The columns a row's words are read from unless its app declares others: the detail, then the summary. */
private const val DefaultDetail = "data3"
private const val SpareDetail = "data4"
private const val DefaultSummary = "data2"

/** The line under a row whose app lets only apps that may place calls open it. */
const val CallsOnly = "starts only from the app itself or the phone's contacts app"

/**
 * The rows of one contact that belong to an installed app and that its app opens: everything
 * else (the number, the address, a synced account's own notes) the contact page already shows or
 * cannot open. Each is named by its app and its own words, by the columns its app declares where
 * it declares them. A row the app's screen opens only for callers holding a permission this
 * launcher does not have stays, with a line saying so. The same words from the same app twice
 * (a person in two of the app's accounts) show once.
 */
fun methodsFrom(rows: List<DataRow>, look: AppLook): List<AppMethod> {
    val found = LinkedHashMap<String, AppMethod>()
    for (row in rows) {
        if (row.mime in CommonKinds) continue
        val pkg = row.accountType?.let(look::ownerOf) ?: continue
        if (!look.installed(pkg)) continue
        val opens = look.opens(openIntent(row.id, row.mime, pkg))
        if (opens == Opens.No) continue
        val appName = look.appName(pkg) ?: pkg
        val text = wordsOf(row, look.kinds(pkg)[row.mime]) ?: appName
        val blocked = (opens as? Opens.NeedsPermission)?.let { blockedLine(it.permission, appName) }
        found.putIfAbsent("$pkg|${row.mime}|$text", AppMethod(row.id, row.mime, pkg, appName, text, blocked))
    }
    return found.values.sortedBy { it.appName.lowercase() }
}

private fun wordsOf(row: DataRow, kind: DataKind?): String? =
    listOfNotNull(kind?.detailColumn ?: DefaultDetail, SpareDetail, kind?.summaryColumn ?: DefaultSummary)
        .firstNotNullOfOrNull { column -> row.columns[column]?.trim()?.takeIf { it.isNotEmpty() } }

private fun blockedLine(permission: String, appName: String) =
    if (permission == Manifest.permission.CALL_PHONE) CallsOnly else "$appName opens this only from its own screens"

/**
 * Opens a contact's row in the app that added it, as the phone's contacts app does: the row by
 * its address and type, handed to that app alone. A chat opens, or a call starts, in that app.
 */
fun openIntent(dataId: Long, mime: String, pkg: String): Intent =
    Intent(Intent.ACTION_VIEW)
        .setDataAndType(ContentUris.withAppendedId(ContactsContract.Data.CONTENT_URI, dataId), mime)
        .setPackage(pkg)

/** The pin for [method] on [contact]'s page. */
fun methodPin(lookup: String, name: String, method: AppMethod) =
    Pin.Method(lookup, name, method.mime, method.pkg, method.text, method.appName)

/**
 * The row [pin] stands for among a contact's [methods]: the one from the same app, of the same
 * kind, with the same words; failing that, the only one from that app of that kind (its words
 * may be written differently on this phone). Never a guess between several.
 */
fun pick(pin: Pin.Method, methods: List<AppMethod>): AppMethod? {
    val same = methods.filter { it.pkg == pin.pkg && it.mime == pin.mime }
    return same.firstOrNull { it.text == pin.text } ?: same.singleOrNull()
}

/** Where a pinned way to reach someone stands now. */
sealed interface MethodState {
    data class Ready(val method: AppMethod) : MethodState
    data object NoAccess : MethodState
    data object ContactGone : MethodState
    data object AppGone : MethodState
    data object MethodGone : MethodState
}

/**
 * What [pin] finds: without contacts access nothing can be said, a contact no longer on the
 * phone ([methods] null) or an app no longer installed is gone, and so is a row the app no
 * longer gives the contact.
 */
fun methodState(pin: Pin.Method, access: Boolean, installed: Boolean, methods: List<AppMethod>?): MethodState = when {
    !access -> MethodState.NoAccess
    methods == null -> MethodState.ContactGone
    !installed -> MethodState.AppGone
    else -> pick(pin, methods)?.let { MethodState.Ready(it) } ?: MethodState.MethodGone
}

/** The line under a pinned way to reach someone that cannot be opened, saying why; null when it can. */
fun methodLine(state: MethodState, pin: Pin.Method): String? = when (state) {
    is MethodState.Ready -> state.method.blocked
    MethodState.NoAccess -> "opens once contacts access is allowed"
    MethodState.ContactGone -> "hold to remove: ${pin.name} is no longer in your contacts"
    MethodState.AppGone -> "hold to remove: ${pin.appName} is not installed"
    MethodState.MethodGone -> "hold to remove: ${pin.appName} no longer offers this"
}

/**
 * The kinds of row an app declares in its contacts description (the file its sync service names),
 * by MIME type, with the columns it says hold each row's summary and detail.
 */
fun readKinds(parser: XmlPullParser): Map<String, DataKind> {
    val kinds = HashMap<String, DataKind>()
    while (parser.next() != XmlPullParser.END_DOCUMENT) {
        if (parser.eventType != XmlPullParser.START_TAG || parser.name != "ContactsDataKind") continue
        val mime = parser.getAttributeValue(AndroidNs, "mimeType") ?: continue
        kinds[mime] = DataKind(mime, parser.getAttributeValue(AndroidNs, "summaryColumn"), parser.getAttributeValue(AndroidNs, "detailColumn"))
    }
    return kinds
}

private const val AndroidNs = "http://schemas.android.com/apk/res/android"
