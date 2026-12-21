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

    fun presence(pkg: String): AppPresence

    fun appName(pkg: String): String?

    /** The kinds of row [pkg] declares for contacts, by MIME type. */
    fun kinds(pkg: String): Map<String, DataKind>

    fun opens(intent: Intent): Opens
}

/** Whether an app is on the phone and can be used: there and on, there but turned off, or not there. */
enum class AppPresence { Ready, Off, Missing }

/** The kinds of row every contact can carry, which the contact page shows in its own way or not at all. */
internal val CommonKinds = setOf(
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
fun methodsFrom(rows: List<DataRow>, phone: AppLook): List<AppMethod> {
    val look = Remembered(phone)
    val found = LinkedHashMap<String, AppMethod>()
    for (row in rows) {
        if (row.mime in CommonKinds) continue
        val pkg = row.accountType?.let(look::ownerOf) ?: continue
        if (look.presence(pkg) != AppPresence.Ready) continue
        val opens = look.opens(openIntent(row.id, row.mime, pkg))
        if (opens == Opens.No) continue
        val appName = look.appName(pkg) ?: pkg
        val text = wordsOf(row, look.kinds(pkg)[row.mime]) ?: appName
        val blocked = (opens as? Opens.NeedsPermission)?.let { blockedLine(it.permission, appName) }
        found.putIfAbsent("$pkg|${row.mime}|$text", AppMethod(row.id, row.mime, pkg, appName, text, blocked))
    }
    return found.values.sortedBy { it.appName.lowercase() }
}

/**
 * [look] asked once per account type and app within one reading: a person's rows mostly come
 * from a few apps, and each answer means asking the system or reading an app's files.
 */
private class Remembered(private val look: AppLook) : AppLook by look {
    private val owners = HashMap<String, String?>()
    private val presences = HashMap<String, AppPresence>()
    private val names = HashMap<String, String?>()
    private val kinds = HashMap<String, Map<String, DataKind>>()

    override fun ownerOf(accountType: String) = owners.getOrPut(accountType) { look.ownerOf(accountType) }
    override fun presence(pkg: String) = presences.getOrPut(pkg) { look.presence(pkg) }
    override fun appName(pkg: String) = names.getOrPut(pkg) { look.appName(pkg) }
    override fun kinds(pkg: String) = kinds.getOrPut(pkg) { look.kinds(pkg) }
}

// A declared kind is read only from the columns it declares: another column may hold anything.
private fun wordsOf(row: DataRow, kind: DataKind?): String? =
    (if (kind == null) listOf(DefaultDetail, SpareDetail, DefaultSummary) else listOfNotNull(kind.detailColumn, kind.summaryColumn))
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

/** One raw contact as the provider gives it: its id, the contact it is part of, and the account type that added it. */
class RawRow(val id: Long, val contactId: Long, val accountType: String?)

/**
 * The contacts each installed app reaches: app package to contact ids, from every raw contact
 * ([raws]) and the kinds of row ([kinds], raw contact id to MIME type) that are not common to all
 * contacts. A contact counts for an app when an account the app owns gave it a kind of row the app's
 * own screen opens for this launcher (one that needs a permission it lacks does not count, so
 * nobody is listed who cannot be opened); the app is asked once per kind. Apps come in the order
 * first met; an app turned off or not installed reaches nobody.
 */
fun reachFrom(raws: List<RawRow>, kinds: List<Pair<Long, String>>, phone: AppLook): Map<String, Set<Long>> {
    val look = Remembered(phone)
    val byRaw = raws.associateBy { it.id }
    val opened = HashMap<String, Boolean>()
    val found = LinkedHashMap<String, MutableSet<Long>>()
    for ((rawId, mime) in kinds) {
        if (mime in CommonKinds) continue
        val raw = byRaw[rawId] ?: continue
        val pkg = raw.accountType?.let(look::ownerOf) ?: continue
        if (look.presence(pkg) != AppPresence.Ready) continue
        if (!opened.getOrPut("$pkg|$mime") { look.opens(openIntent(0, mime, pkg)) == Opens.Yes }) continue
        found.getOrPut(pkg) { LinkedHashSet() } += raw.contactId
    }
    return found
}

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

/**
 * The pin among [pins] that already stands for [method], one of the contact [contactId]'s
 * [methods], whatever lookup key or words it was pinned with: a contact joined or split since,
 * or a row reworded, would otherwise be offered for pinning a second time. [contactOf] gives the
 * contact a pin's lookup key names on this phone.
 */
fun pinnedAs(method: AppMethod, methods: List<AppMethod>, contactId: Long, pins: List<Pin>, contactOf: (String) -> Long?): Pin.Method? =
    pins.filterIsInstance<Pin.Method>().firstOrNull { pin ->
        pin.pkg == method.pkg && pin.mime == method.mime && pick(pin, methods) == method && contactOf(pin.lookup) == contactId
    }

/** Where a pinned way to reach someone stands now. */
sealed interface MethodState {
    data class Ready(val method: AppMethod) : MethodState
    data object NoAccess : MethodState

    /** The contacts could not be read just now, which says nothing about whether the row is still there. */
    data object Unreadable : MethodState
    data object ContactGone : MethodState
    data object AppGone : MethodState
    data object AppOff : MethodState
    data object MethodGone : MethodState
}

/**
 * What [pin] finds: without contacts access nothing can be said, an app no longer installed or a
 * contact no longer on the phone ([methods] null) is gone, an app turned off may come back, and a
 * row the app no longer gives the contact is gone. The app is asked about first: a contact that
 * only the app added leaves with it, gone or turned off, and the app is the reason worth telling.
 * Turned off it may come back with the contact, so that pin is not called gone.
 */
fun methodState(pin: Pin.Method, access: Boolean, app: AppPresence, methods: List<AppMethod>?): MethodState = when {
    !access -> MethodState.NoAccess
    app == AppPresence.Missing -> MethodState.AppGone
    app == AppPresence.Off -> MethodState.AppOff
    methods == null -> MethodState.ContactGone
    else -> pick(pin, methods)?.let { MethodState.Ready(it) } ?: MethodState.MethodGone
}

/** The line under a pinned way to reach someone that cannot be opened, saying why; null when it can. */
fun methodLine(state: MethodState, pin: Pin.Method): String? = when (state) {
    is MethodState.Ready -> state.method.blocked
    MethodState.NoAccess -> "opens once contacts access is allowed; tap to allow it"
    MethodState.Unreadable -> "contacts could not be read just now; tap to try again"
    MethodState.ContactGone -> "hold to remove: ${pin.name} is no longer in your contacts"
    MethodState.AppGone -> "hold to remove: ${pin.appName} is not installed"
    MethodState.AppOff -> "opens once ${pin.appName} is turned on again"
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
