package io.github.xerootg.zunelauncher.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** A pinned app or contact on the home quick list. */
sealed interface Pin {
    val encoded: String

    data class App(val key: String) : Pin {
        override val encoded get() = "app|$key"
    }

    data class Contact(val lookup: String, val id: Long, val name: String) : Pin {
        override val encoded get() = "contact|$lookup|$id|$name"
    }

    companion object {
        fun decode(text: String): Pin? {
            val parts = text.split('|', limit = 4)
            return when {
                parts[0] == "app" && parts.size >= 2 -> App(text.substringAfter('|'))
                parts[0] == "contact" && parts.size == 4 -> parts[2].toLongOrNull()?.let { Contact(parts[1], it, parts[3]) }
                else -> null
            }
        }
    }
}

/** Settings and small lists, held as Compose state and written through to SharedPreferences. */
class Prefs(context: Context) {
    private val store = context.getSharedPreferences("zune", Context.MODE_PRIVATE)

    private val stored = SettingValues.read(store.all)

    var theme by mutableStateOf(stored.theme)
        private set
    var accent by mutableStateOf(stored.accent)
        private set
    var showIcons by mutableStateOf(stored.showIcons)
        private set

    /**
     * Whether now playing shows previous, play and next all the time; otherwise they come up
     * only with a tap on the cover. Shown by default, since a hidden transport is easy to miss.
     */
    var transportAlways by mutableStateOf(stored.transportAlways)
        private set

    /** How fast audiobooks and podcasts play; music and video always play at normal speed. */
    var spokenSpeed by mutableFloatStateOf(store.getFloat("spokenSpeed", 1f))
        private set

    /**
     * Whether the screen swings as one card as the device is moved, its parts at different
     * depths separating a little. On by default; the system's "remove animations" also stops
     * it, without changing this.
     */
    var tilt by mutableStateOf(stored.tilt)
        private set

    private val _ytMusic = MutableStateFlow(stored.ytMusic)

    /**
     * Whether the YouTube Music catalogue is in the marketplace. Off by default: it uses the
     * service's unofficial interface, and while off it is not made at all. A flow, as the
     * marketplace's catalogues follow it outside any screen.
     */
    val ytMusic: StateFlow<Boolean> = _ytMusic

    /**
     * The apps (owner keys) whose conversations the messaging page shows, or null until the
     * owner has chosen; until then the page uses its suggestions.
     */
    var messagingApps by mutableStateOf(if (store.getBoolean("messagingChosen", false)) readList("messagingApps").toSet() else null)
        private set

    /**
     * Whether the launcher's own playback pauses when an earbud comes out of the ear and resumes
     * when it goes back. Off by default.
     */
    var earbudsPause by mutableStateOf(store.getBoolean("earbudsPause", false))
        private set

    /** The connected earbuds' model, by name, the one thing kept about them; null until one is heard. */
    var earbudsModel by mutableStateOf(store.getString("earbudsModel", null))
        private set

    val pins = mutableStateListOf<Pin>().apply { addAll(readList("pins").mapNotNull(Pin::decode)) }
    val recents = mutableStateListOf<String>().apply { addAll(readList("recents")) }

    fun chooseTheme(value: String) {
        theme = value
        store.edit { putString(SettingValues.KEY_THEME, value) }
    }

    fun chooseAccent(pick: AccentPick) {
        accent = accent.with(pick)
        store.edit {
            putInt(SettingValues.KEY_ACCENT, accent.index)
            putBoolean(SettingValues.KEY_ACCENT_SYSTEM, accent.followsSystem)
        }
    }

    fun chooseShowIcons(value: Boolean) {
        showIcons = value
        store.edit { putBoolean(SettingValues.KEY_SHOW_ICONS, value) }
    }

    fun chooseTransportAlways(value: Boolean) {
        transportAlways = value
        store.edit { putBoolean(SettingValues.KEY_TRANSPORT_ALWAYS, value) }
    }

    fun chooseTilt(value: Boolean) {
        tilt = value
        store.edit { putBoolean(SettingValues.KEY_TILT, value) }
    }

    fun chooseYtMusic(value: Boolean) {
        _ytMusic.value = value
        store.edit { putBoolean(SettingValues.KEY_YT_MUSIC, value) }
    }

    fun chooseSpokenSpeed(speed: Float) {
        spokenSpeed = speed
        store.edit { putFloat("spokenSpeed", speed) }
    }

    fun chooseEarbudsPause(value: Boolean) {
        earbudsPause = value
        store.edit { putBoolean("earbudsPause", value) }
    }

    fun chooseEarbudsModel(name: String) {
        earbudsModel = name
        store.edit { putString("earbudsModel", name) }
    }

    fun chooseMessagingApps(owners: Set<String>) {
        messagingApps = owners
        writeList("messagingApps", owners.sorted())
        store.edit { putBoolean("messagingChosen", true) }
    }

    fun isPinned(pin: Pin) = pins.any { it.encoded == pin.encoded }

    fun togglePin(pin: Pin) {
        if (!pins.removeAll { it.encoded == pin.encoded }) pins.add(pin)
        writeList("pins", pins.map { it.encoded })
    }

    fun noteLaunch(appKey: String) {
        recents.remove(appKey)
        recents.add(0, appKey)
        while (recents.size > 8) recents.removeAt(recents.lastIndex)
        writeList("recents", recents)
    }

    /**
     * Whether this app has asked for [permission] before. Android only says "asked and refused
     * for good" by not showing its question, which looks the same as "never asked".
     */
    fun hasAsked(permission: String) = store.getBoolean("asked:$permission", false)

    fun noteAsked(permission: String) {
        store.edit { putBoolean("asked:$permission", true) }
    }

    private fun readList(name: String): List<String> =
        store.getString(name, "").orEmpty().split('\n').filter { it.isNotEmpty() }

    private fun writeList(name: String, values: List<String>) {
        store.edit { putString(name, values.joinToString("\n")) }
    }
}
