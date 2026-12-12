package io.github.xerootg.gemstone.podcasts

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.media.SourceTrouble
import io.github.xerootg.gemstone.nextcloud.NextcloudAccount
import io.github.xerootg.gemstone.sources.Account
import io.github.xerootg.gemstone.sources.gpodder.NextcloudPodcasts
import io.github.xerootg.gemstone.sources.troubleLine
import io.github.xerootg.gemstone.ui.AllLines
import io.github.xerootg.gemstone.ui.GemRow
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * The row that makes the owner's Nextcloud the podcast sync account with one tap, through its
 * gpodder sync app, and stops it with another; a gpodder account kept beside it ([gpodder])
 * waits meanwhile and takes over again after. Greyed, saying why, until Nextcloud is signed in.
 * Its line says what a tap does, whether Nextcloud is in use, and any trouble it is in.
 */
@Composable
internal fun NextcloudSyncRow(app: GemApp, gpodder: Account?) {
    val podcasts = app.sources.nextcloudPodcasts ?: return
    val chosen by podcasts.chosen.collectAsState()
    val state by app.nextcloud.account.state.collectAsState()
    val servers by app.sources.servers.collectAsState()
    val trouble = servers[NextcloudPodcasts.ID]?.access?.collectAsState()?.value?.trouble
    val scope = rememberCoroutineScope()
    val signedIn = state as? NextcloudAccount.State.SignedIn
    // The probe ends with the screen, so busy starts over with it; the line it left stays, but
    // only for the account it was about: another sign-in starts with none.
    var busy by remember { mutableStateOf(false) }
    var problem by rememberSaveable(signedIn?.server, signedIn?.loginName) { mutableStateOf<String?>(null) }
    val host = signedIn?.server?.let { it.toHttpUrlOrNull()?.host ?: it }
    val after = gpodder?.let { "; ${it.label} takes over" }.orEmpty()
    val detail = when {
        busy -> "asking nextcloud for its gpodder sync app…"
        chosen && signedIn == null -> "in use, but nextcloud is signed out: sign in again in settings under accounts; tap to stop using it$after"
        chosen -> listOfNotNull("in use with $host", trouble?.let(::nextcloudSyncLine), "tap to stop using it$after").joinToString(" · ")
        signedIn == null -> NextcloudPodcasts.SIGN_IN_FIRST
        else -> problem ?: ("keep subscriptions and places in step with nextcloud's gpodder sync app; tap to use it" +
            gpodder?.let { " in place of ${it.label}" }.orEmpty())
    }
    GemRow(
        "sync with nextcloud",
        detail = detail,
        detailLines = AllLines,
        enabled = !busy && (chosen || signedIn != null),
        clickLabel = if (chosen) "stop syncing podcasts with nextcloud" else "sync podcasts with nextcloud",
    ) {
        problem = null
        if (chosen) {
            app.sources.stopSyncingPodcastsWithNextcloud()
            return@GemRow
        }
        busy = true
        scope.launch {
            problem = app.sources.syncPodcastsWithNextcloud()
            busy = false
        }
    }
}

/** The line for trouble syncing with Nextcloud, naming where to put a refused sign-in right. */
internal fun nextcloudSyncLine(trouble: SourceTrouble): String = when (trouble) {
    SourceTrouble.SignedOut, SourceTrouble.WrongSignIn -> NextcloudPodcasts.SIGN_IN_AGAIN
    SourceTrouble.Failed -> NextcloudPodcasts.NOT_ANSWERING
    SourceTrouble.Missing -> NextcloudPodcasts.NO_APP
    else -> troubleLine(trouble)
}
