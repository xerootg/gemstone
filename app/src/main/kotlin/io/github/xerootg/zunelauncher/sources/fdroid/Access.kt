package io.github.xerootg.zunelauncher.sources.fdroid

/**
 * What an app can reach on the phone, in plain words, from the permissions it asks for: one line
 * for each thing, in the order the things are listed here, without repeats. A permission this
 * list does not know is named by its own last part, lower case, with spaces for underscores;
 * the ones every app has without asking, and an app's own, are left out.
 */
fun accessWords(permissions: List<String>): List<String> {
    val words = LinkedHashSet<String>()
    for (permission in permissions) {
        val short = permission.substringAfterLast('.')
        if (short in UNREMARKABLE || short.startsWith(FOREGROUND_KIND) || !permission.startsWith("android.permission.")) continue
        words += KNOWN.entries.firstOrNull { short in it.value }?.key ?: short.lowercase().replace('_', ' ')
    }
    return KNOWN.keys.filter { it in words } + words.filter { it !in KNOWN }
}

private val KNOWN = linkedMapOf(
    "the internet" to setOf("INTERNET"),
    "your location" to setOf("ACCESS_FINE_LOCATION", "ACCESS_COARSE_LOCATION", "ACCESS_BACKGROUND_LOCATION"),
    "the camera" to setOf("CAMERA"),
    "the microphone" to setOf("RECORD_AUDIO"),
    "your contacts" to setOf("READ_CONTACTS", "WRITE_CONTACTS", "GET_ACCOUNTS"),
    "your calendar" to setOf("READ_CALENDAR", "WRITE_CALENDAR"),
    "your text messages" to setOf("READ_SMS", "SEND_SMS", "RECEIVE_SMS", "RECEIVE_MMS", "RECEIVE_WAP_PUSH"),
    "phone calls" to setOf("CALL_PHONE", "READ_PHONE_STATE", "READ_PHONE_NUMBERS", "READ_CALL_LOG", "WRITE_CALL_LOG", "ANSWER_PHONE_CALLS", "PROCESS_OUTGOING_CALLS"),
    "your files and media" to setOf(
        "READ_EXTERNAL_STORAGE", "WRITE_EXTERNAL_STORAGE", "MANAGE_EXTERNAL_STORAGE",
        "READ_MEDIA_IMAGES", "READ_MEDIA_VIDEO", "READ_MEDIA_AUDIO", "READ_MEDIA_VISUAL_USER_SELECTED",
    ),
    "body sensors and activity" to setOf("BODY_SENSORS", "BODY_SENSORS_BACKGROUND", "ACTIVITY_RECOGNITION"),
    "nearby devices" to setOf("BLUETOOTH_CONNECT", "BLUETOOTH_SCAN", "BLUETOOTH_ADVERTISE", "NEARBY_WIFI_DEVICES", "UWB_RANGING"),
    "devices on your network" to setOf("ACCESS_LOCAL_NETWORK"),
    "notifications it posts" to setOf("POST_NOTIFICATIONS"),
    "drawing over other apps" to setOf("SYSTEM_ALERT_WINDOW"),
    "installing apps" to setOf("REQUEST_INSTALL_PACKAGES"),
    "every app on the phone" to setOf("QUERY_ALL_PACKAGES"),
    "system settings" to setOf("WRITE_SETTINGS"),
    "starting at power on" to setOf("RECEIVE_BOOT_COMPLETED"),
)

// Granted to every app that asks, with nothing for the owner to weigh.
private val UNREMARKABLE = setOf(
    "ACCESS_NETWORK_STATE", "ACCESS_WIFI_STATE", "CHANGE_NETWORK_STATE", "CHANGE_WIFI_STATE", "CHANGE_WIFI_MULTICAST_STATE",
    "WAKE_LOCK", "VIBRATE", "FOREGROUND_SERVICE", "BLUETOOTH", "BLUETOOTH_ADMIN", "USE_FINGERPRINT", "USE_BIOMETRIC",
    "REQUEST_IGNORE_BATTERY_OPTIMIZATIONS", "SET_WALLPAPER", "NFC", "EXPAND_STATUS_BAR", "REQUEST_DELETE_PACKAGES",
    "SCHEDULE_EXACT_ALARM", "USE_EXACT_ALARM", "READ_SYNC_SETTINGS", "WRITE_SYNC_SETTINGS", "TRANSMIT_IR",
    "MODIFY_AUDIO_SETTINGS",
)

// The kinds of foreground service an app declares (data sync, media playback and so on): each
// only says what its running service is for, granted like the plain one.
private const val FOREGROUND_KIND = "FOREGROUND_SERVICE_"

