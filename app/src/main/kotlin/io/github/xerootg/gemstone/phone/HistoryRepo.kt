package io.github.xerootg.gemstone.phone

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CallLog
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * The phone's history, read from Android's call log every time the phone is opened: the log is
 * the one place every call lands, whoever placed or took it, so the phone keeps none of its own.
 * A number the log named after a contact carries that name with it.
 */
class HistoryRepo(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _entries = MutableStateFlow<List<CallEntry>>(emptyList())

    /** The calls, newest first. */
    val entries: StateFlow<List<CallEntry>> = _entries

    private val _granted = MutableStateFlow(false)

    /** Whether Android lets the launcher read the call log yet. */
    val granted: StateFlow<Boolean> = _granted

    /** Reads again: the log is asked afresh whenever the phone's history comes on screen. */
    fun refresh() {
        scope.launch { readNow() }
    }

    /** The read itself, on the caller's thread; the tests read to the end this way. */
    internal fun readNow() {
        val allowed = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALL_LOG) == PackageManager.PERMISSION_GRANTED
        _granted.value = allowed
        if (!allowed) {
            _entries.value = emptyList()
            return
        }
        val found = ArrayList<CallEntry>()
        try {
            context.contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                arrayOf(
                    CallLog.Calls._ID,
                    CallLog.Calls.NUMBER,
                    CallLog.Calls.TYPE,
                    CallLog.Calls.DATE,
                    CallLog.Calls.DURATION,
                    CallLog.Calls.CACHED_NAME,
                    CallLog.Calls.CACHED_NUMBER_LABEL,
                ),
                null,
                null,
                "${CallLog.Calls.DATE} DESC",
            )?.use { cursor ->
                while (cursor.moveToNext() && found.size < MOST) {
                    val number = cursor.getString(1).orEmpty()
                    val name = cursor.getString(5)?.takeIf { it.isNotBlank() }
                    val label = cursor.getString(6)?.takeIf { it.isNotBlank() }
                    found += CallEntry(
                        id = cursor.getLong(0),
                        number = number,
                        kind = kindOf(cursor.getInt(2)),
                        at = cursor.getLong(3),
                        seconds = cursor.getInt(4),
                        label = label,
                        name = name,
                    )
                }
            }
        } catch (e: Exception) {
            Log.w("HistoryRepo", "call log query failed", e)
        }
        loaded(found)
    }

    /** What the read found stands as the history; the tests ask for this alone. */
    internal fun loaded(entries: List<CallEntry>) {
        _granted.value = true
        _entries.value = entries
    }

    /** What a call log's type means in the phone's words; a kind it has never met is just a call. */
    fun kindOf(type: Int): CallKind = when (type) {
        CallLog.Calls.INCOMING_TYPE -> CallKind.Incoming
        CallLog.Calls.OUTGOING_TYPE -> CallKind.Outgoing
        CallLog.Calls.MISSED_TYPE -> CallKind.Missed
        CallLog.Calls.VOICEMAIL_TYPE -> CallKind.Voicemail
        CallLog.Calls.REJECTED_TYPE -> CallKind.Declined
        CallLog.Calls.BLOCKED_TYPE -> CallKind.Blocked
        CallLog.Calls.ANSWERED_EXTERNALLY_TYPE -> CallKind.AnsweredElsewhere
        else -> CallKind.Call
    }

    companion object {
        /** How far back the history reaches on screen; the log itself keeps every call. */
        const val MOST = 200
    }
}
