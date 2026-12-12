package io.github.xerootg.gemstone.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.sources.fdroid.PhoneApps
import io.github.xerootg.gemstone.updates.LauncherRepo
import io.github.xerootg.gemstone.updates.Obtainium
import io.github.xerootg.gemstone.updates.ReleaseState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import io.github.xerootg.gemstone.ui.Explain
import io.github.xerootg.gemstone.ui.SettingRow

/**
 * The launcher's own updates: asks GitHub for the newest release as the page opens, and says in
 * one line how this copy stands against it. When a newer one is out, it offers to update with
 * Obtainium (which opens Obtainium on this launcher, to add it or, if it already follows it, to
 * its page) or to open the release page. The launcher never downloads or installs itself.
 */
@Composable
internal fun ColumnScope.UpdatesSettings(app: GemApp) {
    val context = LocalContext.current
    val updates = app.launcherUpdates
    LaunchedEffect(Unit) { updates.check() }
    val state by updates.state.collectAsState()
    val obtainium = readOnResume { Obtainium.installed(context) }
    // Asked once, off the main thread: the key a copy is signed with does not change while it
    // runs. Until the answer is in, the line about it is left out rather than shown wrongly.
    val releaseSigned by produceState(true) {
        value = withContext(Dispatchers.Default) { LauncherRepo.RELEASE_SIGNER in PhoneApps(context.packageManager).signers(context.packageName) }
    }
    val running = updates.runningName
    var failed by remember { mutableStateOf<String?>(null) }
    Explain(releaseLine(state, running))
    val newer = state as? ReleaseState.Newer
    if (newer != null) {
        if (!releaseSigned) Explain("this copy was not signed with the release key, so a release can only replace it once this copy is uninstalled.", top = 8f)
        SettingRow("update with obtainium", blocked = Obtainium.NotInstalled.takeUnless { obtainium }) {
            failed = if (Obtainium.add(context, LauncherRepo.ADDRESS)) null else "obtainium could not be opened"
        }
        SettingRow("open the release page") {
            failed = if (openPage(context, newer.release.page)) null else "no app on this phone opens web pages"
        }
    }
    SettingRow("check again", blocked = "checking now".takeIf { state == ReleaseState.Checking }) { updates.check() }
    failed?.let { Explain(it, top = 4f) }
}

/** How this copy, at version [running], stands against the newest release, in one line. */
internal fun releaseLine(state: ReleaseState, running: String): String = when (state) {
    ReleaseState.NotChecked, ReleaseState.Checking -> "checking github for a new version."
    is ReleaseState.Newer -> "version ${state.release.versionName} is out. this is version $running."
    is ReleaseState.Current -> if (state.ahead) {
        "this copy, version $running, is newer than the newest release, ${state.release.versionName}."
    } else {
        "up to date: version $running is the newest."
    }
    is ReleaseState.Failed -> "${state.line}."
}

/** The settings list's line under "updates", only while a newer version is out. */
internal fun releaseRowLine(state: ReleaseState): String? = (state as? ReleaseState.Newer)?.let { "version ${it.release.versionName} is out" }

/** Opens [address] in the owner's browser; false when no app opens it. */
internal fun openPage(context: Context, address: String): Boolean = try {
    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(address)).addCategory(Intent.CATEGORY_BROWSABLE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    true
} catch (e: Exception) {
    false
}
