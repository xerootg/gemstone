package io.github.xerootg.gemstone.data

import android.content.pm.ShortcutInfo
import androidx.core.net.toUri
import android.os.Build
import android.os.PersistableBundle
import android.provider.ContactsContract

/**
 * Telling an app's conversation shortcuts (a chat with a person or a group, which messaging apps
 * publish as they are used) from its other shortcuts, and telling whose they are.
 *
 * The system hands a home app a shortcut without the people the app attached to it. Only an app
 * built with the support library's shortcuts on Android 9 carries them in the shortcut's extras
 * as well, under the keys below; so on later versions no conversation is ever matched to a
 * contact, and it shows under its app alone.
 */
object Conversations {
    private const val PersonCount = "extraPersonCount"
    private const val PersonPrefix = "extraPerson_"
    private const val PersonUri = "uri"
    private const val LongLived = "extraLongLived"
    private const val Locus = "extraLocusId"

    /**
     * Whether [info] is a conversation: so marked, tied to a place in the app, kept by the system
     * for a conversation's notification, or long-lived.
     */
    fun isConversation(info: ShortcutInfo): Boolean {
        val tied = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && info.locusId != null
        val cached = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && info.isCached
        return isConversation(info.categories, tied || cached, info.extras)
    }

    fun isConversation(categories: Set<String>?, tied: Boolean, extras: PersistableBundle?): Boolean =
        categories?.contains(ShortcutInfo.SHORTCUT_CATEGORY_CONVERSATION) == true ||
            tied ||
            extras?.getBoolean(LongLived) == true ||
            extras?.getString(Locus) != null

    /** The addresses of the people the app attached to the shortcut, where it kept them where a home app can read them. */
    fun personUris(extras: PersistableBundle?): List<String> {
        extras ?: return emptyList()
        // The count is the app's word; no more people than the bundle has entries are read.
        return (1..extras.getInt(PersonCount).coerceAtMost(extras.size())).mapNotNull { extras.getPersistableBundle(PersonPrefix + it)?.getString(PersonUri) }
    }

    /**
     * Whether a person's address [uri] is the contact [lookup] / [contactId]: a contacts lookup
     * address with that lookup key, or a contact address with that number. Anything else, a
     * phone number or a name included, is never taken as the contact.
     */
    fun isContact(uri: String, lookup: String, contactId: Long): Boolean {
        val parsed = uri.toUri()
        if (parsed.scheme != "content" || parsed.authority != ContactsContract.AUTHORITY) return false
        val path = parsed.pathSegments
        if (path.firstOrNull() != "contacts" || path.size < 2) return false
        return if (path[1] == "lookup") path.getOrNull(2) == lookup else path[1].toLongOrNull() == contactId && path.size == 2
    }
}
