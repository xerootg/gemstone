package io.github.xerootg.zunelauncher.settings

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import io.github.xerootg.zunelauncher.Screen
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.messaging.countWord
import io.github.xerootg.zunelauncher.scrobbling.ScrobbleAccount
import io.github.xerootg.zunelauncher.scrobbling.scrobbleSources
import io.github.xerootg.zunelauncher.sources.Account
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * The scrobbling page: what it does, how sending goes, a row to the ListenBrainz account, the
 * master choice, then one on/off choice for each place audio comes from. Every choice can be set
 * whether or not a token is saved, so the owner can pick what is reported before the first play.
 */
@Composable
internal fun ColumnScope.ScrobblingSettings(app: ZuneApp, onOpen: (Screen) -> Unit) {
    val settings = app.scrobbling.settings
    val on by settings.on.collectAsState()
    val picked by settings.picked.collectAsState()
    val account by settings.signedIn.collectAsState()
    val refused by settings.refused.collectAsState()
    val stuck by settings.stuck.collectAsState()
    val waiting by app.scrobbling.queue.count.collectAsState()
    val accounts by app.sources.accounts.collectAsState()
    val catalogues by app.sources.switched.collectAsState()
    // The count of listens waiting is read from the phone's storage once, off the main thread.
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { app.scrobbling.queue.load() } }

    SettingHint("reports the songs this launcher plays to your listenbrainz account. videos are never reported.")
    SettingHint(statusLine(account, refused, stuck, on, waiting), top = 8f)
    SettingRow("listenbrainz account") { onOpen(Screen.ScrobbleAccount) }
    Choices(ScrobbleChoices, on, settings::chooseOn, spoken = "scrobbling")

    val sources = scrobbleSources(
        app.localMedia.name,
        accounts.filter { it.kind == Account.SUBSONIC }.map { it.id to it.label },
        catalogues.map { it.source.name to it.label },
    )
    for (source in sources) {
        // picked is read so the rows follow a change; isOn adds the defaults.
        val value = picked[source.key] ?: settings.isOn(source.key)
        SettingHint(
            if (source.server) "${source.label}: if this server already passes on plays itself, keep this off so plays are not counted twice." else source.label,
            top = 16f,
        )
        Choices(ScrobbleChoices, value, { settings.choose(source.key, it) }, spoken = source.label)
    }
}

/** One line on how sending goes: where plays go, or why nothing is sent. */
private fun statusLine(account: ScrobbleAccount?, refused: Boolean, stuck: Boolean, on: Boolean, waiting: Int): String {
    val left = when (waiting) {
        0 -> ""
        1 -> " one listen waits to be sent."
        else -> " ${countWord(waiting)} listens wait to be sent."
    }
    return when {
        account == null -> "no account yet: save your listenbrainz token under listenbrainz account."
        refused -> "the server turned the token down, so nothing is sent: save the token again under listenbrainz account.$left"
        stuck -> "the server is not taking listens, so they wait: check the server address under listenbrainz account.$left"
        !on -> "scrobbling is off: nothing is reported, and the token is kept.$left"
        else -> "reporting to ${account.user} on ${account.address.toHttpUrlOrNull()?.host ?: account.address}.$left"
    }
}
