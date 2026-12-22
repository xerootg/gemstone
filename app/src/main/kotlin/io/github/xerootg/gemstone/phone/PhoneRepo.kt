package io.github.xerootg.gemstone.phone

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract
import android.telecom.TelecomManager
import android.telephony.SmsManager
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * The phone: Android's call log for its history, the launcher's contacts for who a number is,
 * speed dial kept with the launcher's settings, and the keys that place a call, answer one or
 * send a reply to it. Where Android must first be told this launcher is the phone, the history
 * starts with a row that asks.
 */
class Phone(private val context: Context, private val store: PhoneStore) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** The calls, newest first, read afresh whenever the history comes on screen. */
    val history = HistoryRepo(context)

    /** The nine on speed dial. */
    val speedDial: StateFlow<List<SpeedSlot>> = store.speedDial

    /** The store behind them, for what stands in the way of reading the slots. */
    val slots: PhoneStore = store

    private val _directory = MutableStateFlow<List<DirectoryEntry>>(emptyList())

    /** The launcher's contacts with their numbers, for the keypad's match; read on demand. */
    val directory: StateFlow<List<DirectoryEntry>> = _directory

    private val _textsAllowed = MutableStateFlow(false)

    /** Whether a reply may be sent to a call: Android 23 and later ask, earlier versions allow. */
    val textsAllowed: StateFlow<Boolean> = _textsAllowed

    /** The contacts' numbers as the tests hold them; see [refreshDirectory]. */
    internal fun directorySeen(entries: List<DirectoryEntry>) {
        _directory.value = entries
    }

    /** Reads the contacts' numbers again; asked when the keypad comes on screen. */
    fun refreshDirectory() {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            _directory.value = emptyList()
            return
        }
        scope.launch {
            val byName = LinkedHashMap<String, MutableList<Pair<String, String>>>()
            try {
                context.contentResolver.query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    arrayOf(
                        ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY,
                        ContactsContract.CommonDataKinds.Phone.NUMBER,
                        ContactsContract.CommonDataKinds.Phone.TYPE,
                        ContactsContract.CommonDataKinds.Phone.LABEL,
                    ),
                    null,
                    null,
                    "${ContactsContract.CommonDataKinds.Phone.SORT_KEY_PRIMARY} ASC",
                )?.use { cursor ->
                    while (cursor.moveToNext()) {
                        val name = cursor.getString(0)?.takeIf { it.isNotBlank() } ?: continue
                        val number = cursor.getString(1) ?: continue
                        val label = ContactsContract.CommonDataKinds.Phone
                            .getTypeLabel(context.resources, cursor.getInt(2), cursor.getString(3)).toString()
                            .lowercase()
                        byName.getOrPut(name) { ArrayList() } += label to number
                    }
                }
            } catch (e: Exception) {
                Log.w("Phone", "contact numbers query failed", e)
            }
            _directory.value = byName.map { (name, numbers) -> DirectoryEntry(name, numbers) }
        }
    }

    /** Reads the texts permission again, as each time the keypad comes on screen. */
    fun refreshTexts() {
        _textsAllowed.value = ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED
    }

    /**
     * Places a call to [number]: through Telecom, so it goes out the way the phone places its
     * own. Where Android keeps the launcher from placing one (the dialer role refused), the
     * number is handed to whatever dials instead, so a tap is never silently lost. True where
     * the call went out.
     */
    fun call(number: String): Boolean {
        if (number.isBlank()) return false
        try {
            context.getSystemService(TelecomManager::class.java)?.placeCall(Uri.fromParts("tel", number, null), null) ?: return false
            return true
        } catch (e: SecurityException) {
            Log.w("Phone", "Android will not place a call from here; handing the number to the dialer (${e.javaClass.simpleName})")
        }
        start(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null)))
        return false
    }

    /** The number the phone's voicemail is on, or the carrier's own hold-1 shortcut where Android keeps it from the launcher. */
    fun voicemail(): String = try {
        context.getSystemService(TelecomManager::class.java)?.getVoiceMailNumber(null)?.takeIf { it.isNotBlank() } ?: "1"
    } catch (e: SecurityException) {
        "1"
    }

    /** Sends [reply] to [number], answering a call with a text. False where there is no number to text or Android keeps texts from the launcher. */
    fun textReply(number: String, reply: String): Boolean {
        if (number.isBlank()) return false
        return try {
            @Suppress("DEPRECATION")
            SmsManager.getDefault().sendTextMessage(number, null, reply, null, null)
            true
        } catch (e: SecurityException) {
            Log.w("Phone", "Android will not send a text from here (${e.javaClass.simpleName})")
            false
        } catch (e: IllegalArgumentException) {
            Log.w("Phone", "Android will not send a text there")
            false
        }
    }

    /** Opens the form where a new contact is made, with [number] filled in. */
    fun saveContact(number: String) = start(
        Intent(Intent.ACTION_INSERT).apply {
            type = ContactsContract.Contacts.CONTENT_TYPE
            putExtra(ContactsContract.Intents.Insert.PHONE, number)
        },
    )

    /** Speed dial with [slot] added, and kept. */
    fun addSpeedSlot(slot: SpeedSlot) {
        store.keep(SpeedDialRules.add(speedDial.value, slot))
    }

    /** Speed dial without [number], and kept. */
    fun removeSpeedSlot(number: String) {
        store.keep(SpeedDialRules.remove(speedDial.value, number))
    }

    private fun start(intent: Intent) {
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            Log.w("Phone", "no screen for ${intent.action}", e)
        }
    }
}
