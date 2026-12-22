package io.github.xerootg.gemstone.phone

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract
import android.telecom.Call
import android.telecom.InCallService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Telecom's call, as the phone's keys press it. Every word Telecom says back comes through the
 * callbacks, which turn the state the screens show.
 */
private class TelecomLink(private val service: GemInCallService, private val call: Call) : CallLink {
    override val number: String? get() = call.details.handle?.schemeSpecificPart

    override fun answer() = call.answer(android.telecom.VideoProfile.STATE_AUDIO_ONLY)

    override fun decline() {
        // The plain reject of an early API level reads as the same decline to Telecom.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            call.reject(android.telecom.Call.REJECT_REASON_UNWANTED)
        } else {
            @Suppress("DEPRECATION")
            call.reject(false, "")
        }
    }

    override fun end() = call.disconnect()

    override fun hold(held: Boolean) = if (held) call.hold() else call.unhold()

    override fun mute(muted: Boolean) = service.setMuted(muted)

    override fun speaker(on: Boolean) = service.setAudioRoute(
        if (on) android.telecom.CallAudioState.ROUTE_SPEAKER else android.telecom.CallAudioState.ROUTE_EARPIECE,
    )

    override fun tone(c: Char) {
        call.playDtmfTone(c)
        call.stopDtmfTone()
    }
}

/**
 * Telecom hands the phone its calls, and this is where the phone meets them: each call begins the
 * screens (the one an incoming call opens, and the one a call is held on), and each key on them
 * is pressed back on Telecom's own call. Android binds this only while the launcher is the phone.
 */
class GemInCallService : InCallService() {
    private val scope = CoroutineScope(Dispatchers.Main.immediate + kotlinx.coroutines.SupervisorJob())

    override fun onCallAdded(call: Call) {
        val incoming = call.state == Call.STATE_RINGING
        val number = call.details.handle?.schemeSpecificPart.orEmpty()
        val service = this
        scope.launch {
            val name = name(number)
            InCallHub.begin(TelecomLink(service, call), name, incoming)
            startActivity(
                Intent(this@GemInCallService, CallScreen::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            )
        }
        call.registerCallback(callback)
    }

    override fun onCallRemoved(call: Call) {
        call.unregisterCallback(callback)
        InCallHub.gone()
    }

    private val callback = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) {
            when (state) {
                Call.STATE_ACTIVE -> InCallHub.connected(System.currentTimeMillis())
                Call.STATE_DISCONNECTED -> InCallHub.gone()
            }
        }
    }

    /** Who [number] belongs to, from the contacts where the launcher may read them, else the name the log cached. */
    private suspend fun name(number: String): String? = withContext(Dispatchers.IO) {
        if (number.isBlank()) return@withContext null
        try {
            val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
            contentResolver.query(
                uri,
                arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME_PRIMARY),
                null,
                null,
                null,
            )?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
                ?: cachedName(number)
        } catch (e: Exception) {
            null
        }
    }

    /** The name the call log cached for [number], or null. */
    private fun cachedName(number: String): String? = contentResolver.query(
        android.provider.CallLog.Calls.CONTENT_URI,
        arrayOf(android.provider.CallLog.Calls.CACHED_NAME),
        "${android.provider.CallLog.Calls.NUMBER} = ?",
        arrayOf(number),
        "${android.provider.CallLog.Calls.DATE} DESC",
    )?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
}
