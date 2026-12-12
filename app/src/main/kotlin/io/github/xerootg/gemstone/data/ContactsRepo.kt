package io.github.xerootg.gemstone.data

import android.Manifest
import android.content.Context
import android.content.ContentUris
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.graphics.BitmapFactory
import android.util.Log
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** How many contacts' pictures, or their lack, are kept read. */
private const val PhotosKept = 120

/** How many full-size pictures are kept, for the few contact pages opened lately. */
private const val LargePhotosKept = 4

data class Contact(val id: Long, val lookup: String, val name: String, val starred: Boolean)

class ContactMethods(val phones: List<Pair<String, String>>, val emails: List<Pair<String, String>>)

class ContactsRepo(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _contacts = MutableStateFlow<List<Contact>>(emptyList())
    val contacts: StateFlow<List<Contact>> = _contacts

    private val _granted = MutableStateFlow(false)
    val granted: StateFlow<Boolean> = _granted

    // Each contact's own picture as last read, or the lack of one, by contact id. Only the latest
    // are kept, enough for a screenful of rows and the way back up; a fresh read of the contacts
    // lets them all go, as any picture may have changed with them. Rows use the small picture;
    // a contact's page the full one, which is far larger in memory, so only a few are kept.
    private val photos = LruCache<Long, Photo>(PhotosKept)
    private val largePhotos = LruCache<Long, Photo>(LargePhotosKept)

    /** A contact's picture as read, [bitmap] null when they have none. */
    class Photo(val bitmap: ImageBitmap?)

    private fun kept(large: Boolean) = if (large) largePhotos else photos

    // Counts the times the pictures were let go, so a picture on screen reads itself again: one
    // may have changed while the launcher was away.
    private val _photosRead = MutableStateFlow(0)
    val photosRead: StateFlow<Int> = _photosRead

    fun refresh() {
        // Under the same lock a finished read checks, so a read begun before this cannot put its
        // older picture back once the pictures were let go.
        synchronized(photos) {
            photos.evictAll()
            largePhotos.evictAll()
            _photosRead.value++
        }
        _granted.value = context.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
        if (!_granted.value) return
        scope.launch {
            val found = ArrayList<Contact>()
            try {
                context.contentResolver.query(
                    ContactsContract.Contacts.CONTENT_URI,
                    arrayOf(
                        ContactsContract.Contacts._ID,
                        ContactsContract.Contacts.LOOKUP_KEY,
                        ContactsContract.Contacts.DISPLAY_NAME_PRIMARY,
                        ContactsContract.Contacts.STARRED,
                    ),
                    null,
                    null,
                    "${ContactsContract.Contacts.SORT_KEY_PRIMARY} COLLATE LOCALIZED ASC",
                )?.use { cursor ->
                    while (cursor.moveToNext()) {
                        val name = cursor.getString(2)?.takeIf { it.isNotBlank() } ?: continue
                        found += Contact(cursor.getLong(0), cursor.getString(1).orEmpty(), name, cursor.getInt(3) != 0)
                    }
                }
            } catch (e: Exception) {
                Log.w("ContactsRepo", "contact query failed", e)
            }
            _contacts.value = found
        }
    }

    /**
     * The picture of [contactId] already read, or the lack of one, without asking the provider;
     * null when it has not been read yet. Lets a row coming back into view show its picture at once.
     */
    fun cachedPhoto(contactId: Long, large: Boolean = false): Photo? = kept(large)[contactId]

    /**
     * The picture the contact [contactId] was given, the small one or with [large] the full one,
     * or null when it has none or it cannot be read; asked of the contacts provider, so off the
     * main thread. Nothing about the contact is logged.
     */
    suspend fun photo(contactId: Long, large: Boolean = false): ImageBitmap? = withContext(Dispatchers.IO) {
        kept(large)[contactId]?.let { return@withContext it.bitmap }
        val began = _photosRead.value
        val read = try {
            val uri = ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, contactId)
            ContactsContract.Contacts.openContactPhotoInputStream(context.contentResolver, uri, large)
                ?.use { BitmapFactory.decodeStream(it) }
                ?.asImageBitmap()
        } catch (e: Exception) {
            Log.w("ContactsRepo", "contact photo failed: ${e.javaClass.simpleName}")
            null
        }
        // Kept only if the pictures were not let go while it was read; the caller that asked
        // again after the refresh reads it afresh.
        synchronized(photos) {
            if (_photosRead.value == began) kept(large).put(contactId, Photo(read))
        }
        read
    }

    suspend fun methods(contactId: Long): ContactMethods = withContext(Dispatchers.IO) {
        val phones = ArrayList<Pair<String, String>>()
        val emails = ArrayList<Pair<String, String>>()
        try {
            context.contentResolver.query(
                Phone.CONTENT_URI,
                arrayOf(Phone.NUMBER, Phone.TYPE, Phone.LABEL),
                "${Phone.CONTACT_ID} = ?",
                arrayOf(contactId.toString()),
                null,
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val number = cursor.getString(0) ?: continue
                    val label = Phone.getTypeLabel(context.resources, cursor.getInt(1), cursor.getString(2)).toString()
                    if (phones.none { it.second.filter(Char::isDigit) == number.filter(Char::isDigit) }) {
                        phones += label.lowercase() to number
                    }
                }
            }
            context.contentResolver.query(
                Email.CONTENT_URI,
                arrayOf(Email.ADDRESS, Email.TYPE, Email.LABEL),
                "${Email.CONTACT_ID} = ?",
                arrayOf(contactId.toString()),
                null,
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val address = cursor.getString(0) ?: continue
                    val label = Email.getTypeLabel(context.resources, cursor.getInt(1), cursor.getString(2)).toString()
                    if (emails.none { it.second == address }) emails += label.lowercase() to address
                }
            }
        } catch (e: Exception) {
            Log.w("ContactsRepo", "contact detail query failed", e)
        }
        ContactMethods(phones, emails)
    }

    /** Opens the dialer with the number filled in. It never places the call itself. */
    fun dial(number: String?) = start(Intent(Intent.ACTION_DIAL, number?.let { Uri.fromParts("tel", it, null) }))

    fun text(number: String) = start(Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null)))

    fun email(address: String) = start(Intent(Intent.ACTION_SENDTO, Uri.fromParts("mailto", address, null)))

    fun openCard(contact: Contact) =
        start(Intent(Intent.ACTION_VIEW, ContactsContract.Contacts.getLookupUri(contact.id, contact.lookup)))

    private fun start(intent: Intent) {
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            Log.w("ContactsRepo", "no activity for $intent", e)
        }
    }
}
