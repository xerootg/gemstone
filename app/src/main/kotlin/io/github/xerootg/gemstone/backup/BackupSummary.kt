package io.github.xerootg.gemstone.backup

import io.github.xerootg.gemstone.automation.Automation
import io.github.xerootg.gemstone.automation.ChoiceStore
import io.github.xerootg.gemstone.automation.webhooks.WebHookStore
import io.github.xerootg.gemstone.chats.ChatLinks
import io.github.xerootg.gemstone.clock.ClockStore
import io.github.xerootg.gemstone.data.AppChoices
import io.github.xerootg.gemstone.data.Prefs
import io.github.xerootg.gemstone.data.SettingValues
import io.github.xerootg.gemstone.data.StoredFiles
import io.github.xerootg.gemstone.earbuds.EarbudsKeys
import io.github.xerootg.gemstone.email.MailAccounts
import io.github.xerootg.gemstone.keep.KeepAccount
import io.github.xerootg.gemstone.music.countOf
import io.github.xerootg.gemstone.navigation.PlaceStore
import io.github.xerootg.gemstone.nextcloud.NextcloudAccount
import io.github.xerootg.gemstone.scrobbling.ScrobbleSettings
import io.github.xerootg.gemstone.sources.Account
import io.github.xerootg.gemstone.sources.AccountStore
import io.github.xerootg.gemstone.sources.ytmusic.YtMusicAccount
import io.github.xerootg.gemstone.todo.vikunja.VikunjaAccount
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * What an import would put in place, one line an area, as counts and names of kinds: never an
 * address, a name the owner typed or a secret. The lines read the export as the stores keep it,
 * so a part this version cannot read counts as none rather than failing.
 */
object BackupSummary {
    private val json = Json { ignoreUnknownKeys = true }

    fun of(snapshot: Snapshot): List<String> {
        val settings = snapshot.settings[StoredFiles.SETTINGS].orEmpty()
        val signIns = snapshot.settings[StoredFiles.SIGN_INS].orEmpty()
        fun text(values: Map<String, Stored>, key: String): String? = when (val value = values[key]) {
            is Stored.Text -> value.value
            is Stored.Secret -> value.value
            is Stored.SecretIn -> value.json
            else -> null
        }
        fun lines(values: Map<String, Stored>, key: String) = text(values, key).orEmpty().split('\n').count { it.isNotEmpty() }
        fun listSize(values: Map<String, Stored>, key: String) = (parse(text(values, key)) as? JsonArray)?.size ?: 0

        val accounts = text(signIns, AccountStore.LIST)?.let {
            runCatching { json.decodeFromString(ListSerializer(Account.serializer()), it) }.getOrNull()
        }.orEmpty()
        // A server whose sign-in could not be opened where the file was made comes without it.
        val (signedIn, bare) = accounts.partition { signIns[AccountStore.SECRET + it.id] != null }
        val servers = if (signedIn.isEmpty()) {
            "no servers signed in"
        } else {
            countOf(signedIn.size, "server signed in", "servers signed in") + ": " + signedIn.map { kindName(it.kind) }.distinct().joinToString(", ")
        } + if (bare.isEmpty()) "" else ", " + countOf(bare.size, "server without its sign-in", "servers without their sign-ins")

        val chosen = signIns.keys.filter { it.startsWith(ChoiceStore.PREFIX) }.sumOf { listSize(signIns, it) }
        val automation = listOf(
            listSize(signIns, WebHookStore.KEY) to ("web hook" to "web hooks"),
            listSize(signIns, "${Automation.COMMANDS}tasker") to ("tasker task" to "tasker tasks"),
            listSize(signIns, SHORTCUT_ACTIONS) to ("app shortcut" to "app shortcuts"),
            listSize(signIns, "${Automation.COMMANDS}links") to ("link" to "links"),
            chosen to ("chosen scene or lock" to "chosen scenes and locks"),
        ).filter { it.first > 0 }.joinToString(", ") { (n, words) -> countOf(n, words.first, words.second) }

        val ytOn = (settings[SettingValues.KEY_YT_MUSIC] as? Stored.Flag)?.value == true
        val ytVideosOn = (settings[SettingValues.KEY_YT_VIDEOS] as? Stored.Flag)?.value == true
        val ytSignedIn = signIns[YtMusicAccount.KEY] != null
        val listens = (parse(snapshot.files[FileAreas.LISTENS]) as? JsonObject)?.get("listens")?.let { it as? JsonArray }?.size ?: 0
        val scrobbling = if (signIns[ScrobbleSettings.ACCOUNT] != null) "signed in, ${countOf(listens, "listen", "listens")} waiting" else "not signed in"

        val names = settings.mapValues { (_, value) -> (value as? Stored.Text)?.value }
        val feeds = parse(snapshot.files[FileAreas.PODCASTS]) as? JsonObject
        val subscriptions = (feeds?.get("subscriptions") as? JsonArray)?.size ?: 0
        val places = (feeds?.get("plays") as? JsonObject)?.size ?: 0
        val kept = ((parse(snapshot.files[FileAreas.KEPT]) as? JsonObject)?.get("items") as? JsonObject)?.size ?: 0
        val ratings = snapshot.settings[StoredFiles.RATINGS].orEmpty().size
        val earbuds = text(snapshot.settings[StoredFiles.EARBUDS_KEYS].orEmpty(), EarbudsKeys.KEY).orEmpty().lines().count { it.isNotBlank() }

        return listOfNotNull(
            servers,
            "automation: " + automation.ifEmpty { "nothing added" },
            "youtube music: " + (if (ytOn) "on" else "off") + (if (ytVideosOn) ", videos: on" else "") + if (ytSignedIn) ", signed in" else "",
            "listenbrainz: $scrobbling",
            countOf(listSize(settings, PlaceStore.KEY), "saved place", "saved places"),
            // Said only when the file has some.
            listSize(settings, ClockStore.KEY_ALARMS).takeIf { it > 0 }?.let { countOf(it, "alarm", "alarms") },
            // Said only when the file has some.
            listSize(settings, MailAccounts.KEY).takeIf { it > 0 }?.let { countOf(it, "mail account", "mail accounts") },
            listOf(
                countOf(lines(settings, Prefs.KEY_PINS), "pin", "pins"),
                countOf(AppChoices.names(names).size, "renamed app", "renamed apps"),
                countOf(AppChoices.hidden(names).size, "hidden app", "hidden apps"),
            ).joinToString(", "),
            countOf(subscriptions, "podcast", "podcasts") + ", " + countOf(places, "place in an episode", "places in episodes"),
            // Ratings name songs by the phone's own media ids, which only mean the same songs there.
            countOf(ratings, "rating of the phone's songs", "ratings of the phone's songs") + if (ratings > 0) ", matching only on the phone they came from" else "",
            countOf(kept, "item kept offline", "items kept offline") + if (kept > 0) ", downloaded again" else "",
            countOf(earbuds, "set of earbuds' keys", "sets of earbuds' keys"),
            "google keep: " + if (signIns[KeepAccount.KEY] != null) "signed in" else "not signed in",
            // Signed in only when the session came with it; one signed out comes as its address alone.
            // Said only when the file has a Vikunja account at all.
            signIns[VikunjaAccount.KEY]?.let { "vikunja: " + if (it is Stored.SecretIn) "signed in" else "not signed in" },
            // The same for Nextcloud: signed in only when the app password came with it.
            signIns[NextcloudAccount.KEY]?.let { "nextcloud: " + if (it is Stored.SecretIn) "signed in" else "not signed in" },
            // Said only when the file has some.
            listSize(signIns, ChatLinks.KEY).takeIf { it > 0 }?.let { countOf(it, "conversation link", "conversation links") },
            "theme, accent and every other choice",
        )
    }

    /** Whether the file has the owner's own font files chosen, whose files it does not hold. */
    fun ownFonts(snapshot: Snapshot): Boolean =
        (snapshot.settings[StoredFiles.SETTINGS]?.get(SettingValues.KEY_OWN_FONTS) as? Stored.Flag)?.value == true

    /**
     * How many shortcuts the file has pinned on home or chosen as automation actions. A
     * launcher may only pin a shortcut its app still lists or one it pinned itself, so one an app
     * pinned to home on its own has to be pinned again from that app after an import.
     */
    fun shortcuts(snapshot: Snapshot): Int {
        val settings = snapshot.settings[StoredFiles.SETTINGS].orEmpty()
        val pins = ((settings[Prefs.KEY_PINS] as? Stored.Text)?.value).orEmpty().split('\n').count { it.startsWith(SHORTCUT_PIN) }
        val chosen = (snapshot.settings[StoredFiles.SIGN_INS]?.get(SHORTCUT_ACTIONS) as? Stored.Secret)?.value
        return pins + ((parse(chosen) as? JsonArray)?.size ?: 0)
    }

    private const val SHORTCUT_PIN = "shortcut|"
    private val SHORTCUT_ACTIONS = "${Automation.COMMANDS}shortcuts"

    private fun parse(text: String?): JsonElement? = text?.let { runCatching { json.parseToJsonElement(it) }.getOrNull() }

    private fun kindName(kind: String) = when (kind) {
        Account.HOME_ASSISTANT -> "home assistant"
        else -> kind
    }
}
