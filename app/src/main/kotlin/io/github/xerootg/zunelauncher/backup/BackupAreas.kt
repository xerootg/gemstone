package io.github.xerootg.zunelauncher.backup

import io.github.xerootg.zunelauncher.automation.Automation
import io.github.xerootg.zunelauncher.automation.webhooks.WebHookStore
import io.github.xerootg.zunelauncher.data.Prefs
import io.github.xerootg.zunelauncher.data.StoredFiles
import io.github.xerootg.zunelauncher.earbuds.EarbudsKeys
import io.github.xerootg.zunelauncher.scrobbling.ScrobbleSettings
import io.github.xerootg.zunelauncher.sources.AccountStore
import io.github.xerootg.zunelauncher.sources.ytmusic.MAY_HOLD_DATA
import io.github.xerootg.zunelauncher.sources.ytmusic.YtMusicAccount

/**
 * One preference file the export carries. Keys that [leftOut] says belong to this install alone
 * are neither exported nor replaced on import. A key [sealed] says is sealed with the key store
 * is carried opened; a key in [sealedFields] holds a plain JSON object with that one field sealed.
 */
internal class SettingArea(
    val file: String,
    val leftOut: (String) -> Boolean = { false },
    val sealed: (String) -> Boolean = { false },
    val sealedFields: Map<String, String> = emptyMap(),
)

/**
 * Every preference file the export carries. A value sealed with the key store and not listed
 * here would be carried still sealed and could not be opened by another install, so every new
 * sealed value is added here.
 *
 * Left out: whether each permission was asked for (the new install has asked nothing yet, and
 * taking the old answers would stop it asking), the mark that the sign-in browser may hold data
 * (it names this install's browser storage), and the release check's file, which is only what
 * the newest release was when last asked.
 */
internal val SettingAreas = listOf(
    SettingArea(StoredFiles.SETTINGS, leftOut = { it.startsWith(Prefs.ASKED) }),
    SettingArea(
        StoredFiles.SIGN_INS,
        leftOut = { it == MAY_HOLD_DATA },
        sealed = {
            it.startsWith(AccountStore.SECRET) || it == WebHookStore.KEY || it.startsWith(Automation.COMMANDS) ||
                it == YtMusicAccount.KEY || it == ScrobbleSettings.OLD_TOKEN
        },
        sealedFields = mapOf(ScrobbleSettings.ACCOUNT to ScrobbleSettings.TOKEN_FIELD),
    ),
    SettingArea(StoredFiles.SCROBBLING),
    SettingArea(StoredFiles.OFFLINE),
    SettingArea(StoredFiles.RATINGS),
    SettingArea(StoredFiles.EARBUDS_KEYS, sealed = { it == EarbudsKeys.KEY }),
)

/**
 * The whole files the export carries, by the name each goes under in it: the podcast
 * subscriptions with the places in their episodes, the listens waiting to be reported, and what
 * is kept for offline listening (the list only: the audio is downloaded again). The feeds'
 * episode lists, the caches and the app catalogue are left out, as each is read again.
 */
object FileAreas {
    const val PODCASTS = "podcasts"
    const val LISTENS = "listens"
    const val KEPT = "kept"
    val all = listOf(PODCASTS, LISTENS, KEPT)
}
