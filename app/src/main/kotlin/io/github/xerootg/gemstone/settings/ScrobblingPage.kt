package io.github.xerootg.gemstone.settings

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import io.github.xerootg.gemstone.motion.HeroOrigin
import io.github.xerootg.gemstone.Screen
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.messaging.countWord
import io.github.xerootg.gemstone.scrobbling.ScrobbleAccount
import io.github.xerootg.gemstone.scrobbling.Stuck
import io.github.xerootg.gemstone.scrobbling.scrobbleSources
import io.github.xerootg.gemstone.sources.Account
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import io.github.xerootg.gemstone.ui.Explain
import io.github.xerootg.gemstone.ui.GroupGap
import io.github.xerootg.gemstone.ui.Heading
import io.github.xerootg.gemstone.ui.SettingRow
import io.github.xerootg.gemstone.ui.SettingLink

/**
 * The scrobbling page: what it does, how sending goes, a row to the ListenBrainz account, the
 * master choice, then one on/off choice for each place audio comes from. Every choice can be set
 * whether or not a token is saved, so the owner can pick what is reported before the first play.
 */
@Composable
internal fun ColumnScope.ScrobblingSettings(app: GemApp, onOpen: (Screen, HeroOrigin?) -> Unit) {
    val settings = app.scrobbling.settings
    val on by settings.on.collectAsState()
    val picked by settings.picked.collectAsState()
    val account by settings.signedIn.collectAsState()
    val refused by settings.refused.collectAsState()
    val stuck by settings.stuck.collectAsState()
    val unreadable by settings.unreadable.collectAsState()
    val waiting by app.scrobbling.queue.count.collectAsState()
    val accounts by app.sources.accounts.collectAsState()
    val catalogues by app.sources.switched.collectAsState()
    // The count of listens waiting is read from the phone's storage once, off the main thread,
    // and the saved token is opened once and let go, to find out whether it still can be.
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            app.scrobbling.queue.load()
            settings.credentials()
        }
    }

    Explain("reports the songs this launcher plays to your listenbrainz account. videos are never reported.")
    Explain(statusLine(account, refused, unreadable, stuck, on, waiting), top = 8f)
    SettingLink("listenbrainz account", title = "listenbrainz") { onOpen(Screen.ScrobbleAccount, it) }
    Choices(ScrobbleChoices, on, settings::chooseOn, spoken = "scrobbling")

    val sources = scrobbleSources(
        app.localMedia.name,
        accounts.filter { it.kind == Account.SUBSONIC }.map { it.id to it.label },
        catalogues.map { it.source.name to it.label },
    )
    for (source in sources) {
        // picked is read so the rows follow a change; isOn adds the defaults.
        val value = picked[source.key] ?: settings.isOn(source.key)
        Heading(source.label, gap = GroupGap)
        if (source.server) Explain("if this server already passes on plays itself, keep this off so plays are not counted twice.", top = 4f)
        Choices(ScrobbleSourceChoices, value, { settings.choose(source.key, it) }, spoken = source.label)
    }
}

/** One line on how sending goes: where plays go, or why nothing is sent. */
private fun statusLine(account: ScrobbleAccount?, refused: Boolean, unreadable: Boolean, stuck: Stuck?, on: Boolean, waiting: Int): String {
    val left = when (waiting) {
        0 -> ""
        1 -> " one listen waits to be sent."
        else -> " ${countWord(waiting)} listens wait to be sent."
    }
    return when {
        account == null -> "no account yet: save your listenbrainz token under listenbrainz account."
        refused -> "the server turned the token down, so nothing is sent: save the token again under listenbrainz account.$left"
        unreadable -> "this phone can no longer read the saved token, so nothing is sent: save the token again under listenbrainz account.$left"
        stuck == Stuck.NotTaken -> "the server is not taking listens, so they wait: check the server address under listenbrainz account.$left"
        stuck == Stuck.Malformed -> "the server turned several listens down as not valid, so the rest wait until the launcher starts again or the account is saved again.$left"
        !on -> "scrobbling is off: nothing is reported, and the token is kept.$left"
        else -> "reporting to ${account.user} on ${account.address.toHttpUrlOrNull()?.host ?: account.address}.$left"
    }
}
