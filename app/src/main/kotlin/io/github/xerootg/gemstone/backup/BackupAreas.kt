package io.github.xerootg.gemstone.backup

import io.github.xerootg.gemstone.automation.Automation
import io.github.xerootg.gemstone.automation.webhooks.WebHookStore
import io.github.xerootg.gemstone.chats.ChatLinks
import io.github.xerootg.gemstone.data.Prefs
import io.github.xerootg.gemstone.data.StoredFiles
import io.github.xerootg.gemstone.earbuds.EarbudsKeys
import io.github.xerootg.gemstone.keep.KeepAccount
import io.github.xerootg.gemstone.nextcloud.NextcloudAccount
import io.github.xerootg.gemstone.nextcloud.NextcloudCleanup
import io.github.xerootg.gemstone.nextcloud.NextcloudWaiting
import io.github.xerootg.gemstone.scrobbling.ScrobbleSettings
import io.github.xerootg.gemstone.sources.AccountStore
import io.github.xerootg.gemstone.sources.ytmusic.MAY_HOLD_DATA
import io.github.xerootg.gemstone.sources.ytmusic.YtMusicAccount
import io.github.xerootg.gemstone.todo.vikunja.VikunjaAccount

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
 * Left out: whether each permission was asked for or refused (the new install has asked nothing yet, and
 * taking the old answers would stop it asking), the mark that the sign-in browser may hold data
 * (it names this install's browser storage), Google Keep's access token (it runs out within the
 * hour and is made again from the master token, which does go), a Nextcloud sign-in waiting for
 * access to be granted (its token is for that one sign-in on this phone) and the Nextcloud app
 * passwords still to be deleted (sealed with this phone's key, and owed by this phone), and the
 * release check's file,
 * which is only what the newest release was when last asked. The Google Keep notes and the
 * Vikunja tasks last read are kept in folders of their own that no area names, so they never go
 * either; nor do the ids the mail apps gave their accounts, kept in a file of their own (they
 * name the apps as set up on this phone).
 */
internal val SettingAreas = listOf(
    SettingArea(StoredFiles.SETTINGS, leftOut = { it.startsWith(Prefs.ASKED) || it.startsWith(Prefs.REFUSED) }),
    SettingArea(
        StoredFiles.SIGN_INS,
        leftOut = { it == MAY_HOLD_DATA || it == KeepAccount.ACCESS || it == NextcloudWaiting.KEY || it == NextcloudCleanup.KEY },
        sealed = {
            it.startsWith(AccountStore.SECRET) || it == WebHookStore.KEY || it.startsWith(Automation.COMMANDS) ||
                it == YtMusicAccount.KEY || it == ScrobbleSettings.OLD_TOKEN || it == KeepAccount.KEY || it == ChatLinks.KEY
        },
        sealedFields = mapOf(
            ScrobbleSettings.ACCOUNT to ScrobbleSettings.TOKEN_FIELD,
            VikunjaAccount.KEY to VikunjaAccount.SESSION_FIELD,
            NextcloudAccount.KEY to NextcloudAccount.PASSWORD_FIELD,
        ),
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
