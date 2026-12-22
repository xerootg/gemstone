package io.github.xerootg.gemstone.phone

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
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
            call.reject(android.telecom.Call.REJECT_REASON_DECLINED)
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
        // Held long enough to be heard: a menu that waits for the tone needs the length.
        Handler(Looper.getMainLooper()).postDelayed({ call.stopDtmfTone() }, 180)
    }
}

/**
 * Telecom hands the phone its calls, and this is where the phone meets them: each call begins the
 * screens (the one an incoming call opens, and the one a call is held on), and each key on them
 * is pressed back on Telecom's own call. Android binds this only while the launcher is the phone.
 */
class GemInCallService : InCallService() {
    private val scope = CoroutineScope(Dispatchers.Main.immediate + kotlinx.coroutines.SupervisorJob())

    /** The calls Telecom has handed over, each with the link its keys press. */
    private val links = LinkedHashMap<Call, TelecomLink>()

    override fun onCallAdded(call: Call) {
        val incoming = call.state == Call.STATE_RINGING
        val number = call.details.handle?.schemeSpecificPart.orEmpty()
        val link = TelecomLink(this, call)
        links[call] = link
        call.registerCallback(callback)
        scope.launch {
            val name = name(number)
            InCallHub.begin(link, name, incoming)
            startActivity(
                Intent(this@GemInCallService, CallScreen::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            )
        }
    }

    override fun onCallRemoved(call: Call) {
        val link = links.remove(call) ?: return
        call.unregisterCallback(callback)
        InCallHub.gone(link)
    }

    private val callback = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) {
            // A disconnected call is removed right after, and the removal is what clears the screens.
            if (state == Call.STATE_ACTIVE) InCallHub.connected(System.currentTimeMillis())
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
