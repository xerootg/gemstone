package io.github.xerootg.gemstone.data

import io.github.xerootg.gemstone.settings.refusedOnce
import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * A pinned app, contact, way to reach a contact, saved place, saved place by one chosen way, app
 * shortcut, conversation link or automation action on the home quick list.
 */
sealed interface Pin {
    val encoded: String

    /** What makes two pins the same pin, whatever else they carry; a pin that carries a name to show is the same under any name. */
    val identity: String get() = encoded

    data class App(val key: String) : Pin {
        override val encoded get() = "app|$key"
    }

    data class Contact(val lookup: String, val id: Long, val name: String) : Pin {
        override val encoded get() = "contact|$lookup|$id|$name"
    }

    /** A saved place by its id, so the pin follows the place through edits. */
    data class Place(val id: String) : Pin {
        override val encoded get() = "place|$id"
    }

    /**
     * A saved place by its [id] taken one chosen way, whatever the place's default: the app [pkg]
     * asked to do [mode] (a navigation mode's key). The same place by another way is another pin.
     * [placeName] and [appName] are kept to name the pin once the place or the app is gone. The
     * names are the owner's and the app's own text, so every part is escaped.
     */
    data class PlaceWay(val id: String, val mode: String, val pkg: String, val placeName: String, val appName: String) : Pin {
        override val encoded get() = listOf("placeway", id, mode, pkg, placeName, appName).joinToString("|") { escape(it) }
        override val identity get() = listOf("placeway", id, mode, pkg).joinToString("|") { escape(it) }
    }

    /**
     * One of an app's shortcuts, by the app's key (which names its profile) and the shortcut's
     * id. [label] is kept so the pin can still be named once the app stops offering it. The
     * system knows a shortcut by package, profile and id alone, so the activity in the key does
     * not make it a different pin. The id
     * and label are the app's own text, so they are escaped to keep the separators unambiguous.
     */
    data class Shortcut(val appKey: String, val id: String, val label: String) : Pin {
        override val encoded get() = "shortcut|$appKey|${escape(id)}|${escape(label)}"
        override val identity get() = "shortcut|${appKey.substringBefore('/')}#${appKey.substringAfterLast('#')}|${escape(id)}"
    }

    /**
     * One way a messaging app reaches a person (a chat, a call), as the app added it to their
     * contact. A contact's data rows are numbered afresh on every phone, so the pin holds what
     * finds the row again anywhere: the contact's [lookup] key, the row's [mime] type, the app's
     * [pkg] and the row's own words ([text]). [name] and [appName] are kept to name the pin while
     * the row cannot be found. Every part is outside text, so each is escaped.
     */
    data class Method(val lookup: String, val name: String, val mime: String, val pkg: String, val text: String, val appName: String) : Pin {
        override val encoded get() = listOf("method", lookup, mime, pkg, text, name, appName).joinToString("|") { escape(it) }
        override val identity get() = listOf("method", lookup, mime, pkg, text).joinToString("|") { escape(it) }
    }

    /**
     * A conversation link the owner saved, by its id (the link itself is kept sealed with the
     * others, never here). [name] and [app] (a chat app's id) are kept to name the pin while the
     * links cannot be read or once it is gone. The name is the owner's text, so every part is escaped.
     */
    data class ChatLink(val id: String, val name: String, val app: String) : Pin {
        override val encoded get() = listOf("chatlink", id, name, app).joinToString("|") { escape(it) }
        override val identity get() = "chatlink|${escape(id)}"
    }

    /**
     * An automation action by its id, with the name it had when pinned to show until its
     * provider has answered. Whether a tap fires it is decided afresh each time from the action
     * itself, never from the pin.
     */
    data class Action(val id: String, val name: String) : Pin {
        override val encoded get() = "action|$id|$name"
        override val identity get() = "action|$id"
    }

    companion object {
        fun decode(text: String): Pin? {
            val parts = text.split('|', limit = 4)
            return when {
                parts[0] == "app" && parts.size >= 2 -> App(text.substringAfter('|'))
                parts[0] == "contact" && parts.size == 4 -> parts[2].toLongOrNull()?.let { Contact(parts[1], it, parts[3]) }
                parts[0] == "place" && parts.size >= 2 -> Place(text.substringAfter('|'))
                // The app key has to name its profile, as shortcuts are only ever reached in it.
                parts[0] == "shortcut" && parts.size == 4 && parts[1].substringAfterLast('#', "").toLongOrNull() != null ->
                    runCatching { Shortcut(parts[1], unescape(parts[2]), unescape(parts[3])) }.getOrNull()?.takeIf { it.id.isNotEmpty() }
                // Action ids have no '|', so everything after the second one is the name.
                parts[0] == "action" && parts.size >= 3 -> Action(parts[1], text.substringAfter('|').substringAfter('|'))
                parts[0] == "method" -> decodeMethod(text)
                parts[0] == "placeway" -> decodePlaceWay(text)
                parts[0] == "chatlink" -> decodeChatLink(text)
                else -> null
            }
        }

        private fun decodeMethod(text: String): Method? {
            val parts = text.split('|')
            if (parts.size != 7) return null
            val read = runCatching { parts.map(::unescape) }.getOrNull() ?: return null
            val method = Method(lookup = read[1], name = read[5], mime = read[2], pkg = read[3], text = read[4], appName = read[6])
            return method.takeIf { it.lookup.isNotEmpty() && it.mime.isNotEmpty() && it.pkg.isNotEmpty() }
        }

        private fun decodePlaceWay(text: String): PlaceWay? {
            val parts = text.split('|')
            if (parts.size != 6) return null
            val read = runCatching { parts.map(::unescape) }.getOrNull() ?: return null
            val pin = PlaceWay(id = read[1], mode = read[2], pkg = read[3], placeName = read[4], appName = read[5])
            return pin.takeIf { it.id.isNotEmpty() && it.mode.isNotEmpty() && it.pkg.isNotEmpty() }
        }

        private fun decodeChatLink(text: String): ChatLink? {
            val parts = text.split('|')
            if (parts.size != 4) return null
            val read = runCatching { parts.map(::unescape) }.getOrNull() ?: return null
            return ChatLink(id = read[1], name = read[2], app = read[3]).takeIf { it.id.isNotEmpty() && it.app.isNotEmpty() }
        }

        private fun escape(text: String) = URLEncoder.encode(text, "UTF-8")

        private fun unescape(text: String) = URLDecoder.decode(text, "UTF-8")
    }
}

/** Settings and small lists, held as Compose state and written through to SharedPreferences. */
class Prefs(context: Context) {
    private val store = context.getSharedPreferences(StoredFiles.SETTINGS, Context.MODE_PRIVATE)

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

    /**
     * Whether the owner's own font files (see OwnFonts) draw the launcher's type. Only the choice
     * is a setting; the files stay on this phone.
     */
    var ownFonts by mutableStateOf(stored.ownFonts)
        private set

    /** The order of home's quick list parts, top to bottom. */
    var homeOrder by mutableStateOf(stored.homeOrder)
        private set

    /** The quick list parts showing only their heading. */
    var homeFolded by mutableStateOf(stored.homeFolded)
        private set

    /** How the quick list's "new" part shows notifications. */
    var notesView by mutableStateOf(stored.notesView)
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

    val pins = mutableStateListOf<Pin>().apply { addAll(readList(KEY_PINS).mapNotNull(Pin::decode)) }
    val recents = mutableStateListOf<String>().apply { addAll(readList("recents")) }

    private val _appNames = MutableStateFlow(AppChoices.names(store.all))

    /**
     * The owner's own names for apps, by app key (so per profile). Only the launcher's label:
     * the app is not touched. A flow, as the apps list follows it outside any screen.
     */
    val appNames: StateFlow<Map<String, String>> = _appNames

    private val _hiddenApps = MutableStateFlow(AppChoices.hidden(store.all))

    /** The apps (by key) left out of the apps list, search, history and suggestions. */
    val hiddenApps: StateFlow<Set<String>> = _hiddenApps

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

    fun chooseOwnFonts(value: Boolean) {
        ownFonts = value
        store.edit { putBoolean(SettingValues.KEY_OWN_FONTS, value) }
    }

    fun chooseYtMusic(value: Boolean) {
        _ytMusic.value = value
        store.edit { putBoolean(SettingValues.KEY_YT_MUSIC, value) }
    }

    fun moveHomeSection(section: HomeSection, by: Int) {
        homeOrder = HomeSections.moved(homeOrder, section, by)
        store.edit { putString(SettingValues.KEY_HOME_ORDER, HomeSections.encode(homeOrder)) }
    }

    fun toggleHomeFolded(section: HomeSection) {
        homeFolded = HomeSections.toggled(homeFolded, section)
        store.edit { putString(SettingValues.KEY_HOME_FOLDED, HomeSections.encode(homeFolded)) }
    }

    fun chooseNotesView(view: NotesView) {
        notesView = view
        store.edit { putString(SettingValues.KEY_NOTES_VIEW, view.id) }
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

    fun isPinned(pin: Pin) = pins.any { it.identity == pin.identity }

    fun togglePin(pin: Pin) {
        if (!pins.removeAll { it.identity == pin.identity }) pins.add(pin)
        writeList(KEY_PINS, pins.map { it.encoded })
    }

    fun unpin(pin: Pin) {
        if (pins.removeAll { it.identity == pin.identity }) writeList(KEY_PINS, pins.map { it.encoded })
    }

    /** Puts [change] of each pin in its place, keeping the order; written only when one changed. */
    fun updatePins(change: (Pin) -> Pin) {
        var changed = false
        for (i in pins.indices) {
            val now = change(pins[i])
            if (now != pins[i]) {
                pins[i] = now
                changed = true
            }
        }
        if (changed) writeList(KEY_PINS, pins.map { it.encoded })
    }

    /** Names the app [key] [name]; an empty name gives it back its own. */
    fun renameApp(key: String, name: String) {
        _appNames.value = if (name.isEmpty()) _appNames.value - key else _appNames.value + (key to name)
        store.edit { putString(AppChoices.KEY_NAMES, AppChoices.encodeNames(_appNames.value)) }
    }

    fun hideApp(key: String, hidden: Boolean) {
        _hiddenApps.value = if (hidden) _hiddenApps.value + key else _hiddenApps.value - key
        store.edit { putString(AppChoices.KEY_HIDDEN, AppChoices.encodeHidden(_hiddenApps.value)) }
    }

    /** Forgets the name and hiding of every launcher entry of [pkg] in the profile [serial], once it is uninstalled there. */
    fun forgetApp(pkg: String, serial: Long) {
        val names = _appNames.value.filterKeys { !AppChoices.belongsTo(it, pkg, serial) }
        val hidden = _hiddenApps.value.filterTo(HashSet()) { !AppChoices.belongsTo(it, pkg, serial) }
        if (names == _appNames.value && hidden == _hiddenApps.value) return
        _appNames.value = names
        _hiddenApps.value = hidden
        store.edit {
            putString(AppChoices.KEY_NAMES, AppChoices.encodeNames(_appNames.value))
            putString(AppChoices.KEY_HIDDEN, AppChoices.encodeHidden(_hiddenApps.value))
        }
    }

    fun noteLaunch(appKey: String) {
        // A hidden app opened from a pin, a notification or search would only take the place
        // of an app the history can show.
        if (appKey in _hiddenApps.value) return
        recents.remove(appKey)
        recents.add(0, appKey)
        while (recents.size > 8) recents.removeAt(recents.lastIndex)
        writeList("recents", recents)
    }

    /**
     * Whether the owner has refused [permission] before (see refusedOnce). Android only says
     * "refused for good" by not showing its question, which looks the same as "never asked".
     */
    fun hasRefused(permission: String) = store.getBoolean("$REFUSED$permission", false)

    /**
     * Keeps how a question about [permission] just came back, [rationale] read straight after
     * it: that it was asked, and whether that was a refusal (see refusedOnce). An allow clears
     * an old refusal, so access taken back later in system settings is asked for afresh.
     */
    fun noteAnswer(permission: String, granted: Boolean, rationale: Boolean) {
        val askedBefore = store.getBoolean("$ASKED$permission", false)
        store.edit {
            putBoolean("$ASKED$permission", true)
            when {
                granted -> remove("$REFUSED$permission")
                refusedOnce(granted, rationale, askedBefore) -> putBoolean("$REFUSED$permission", true)
            }
        }
    }

    private fun readList(name: String): List<String> = listIn(store, name)

    private fun writeList(name: String, values: List<String>) {
        store.edit { putString(name, values.joinToString("\n")) }
    }

    companion object {
        /** The home pins, one encoded pin a line. */
        const val KEY_PINS = "pins"

        /** Whether a permission was asked for is kept under this and its name. */
        const val ASKED = "asked:"

        /** Whether the owner refused a permission is kept under this and its name. */
        const val REFUSED = "refused:"

        /** The apps of the shortcuts pinned on home in [store], read without making a whole [Prefs]. */
        fun shortcutApps(store: SharedPreferences): List<String> =
            listIn(store, KEY_PINS).mapNotNull(Pin::decode).filterIsInstance<Pin.Shortcut>().map { it.appKey }

        private fun listIn(store: SharedPreferences, name: String): List<String> =
            store.getString(name, "").orEmpty().split('\n').filter { it.isNotEmpty() }
    }
}
