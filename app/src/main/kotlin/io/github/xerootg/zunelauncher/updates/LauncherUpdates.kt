package io.github.xerootg.zunelauncher.updates

import io.github.xerootg.zunelauncher.sources.KeyValues
import io.github.xerootg.zunelauncher.sources.fetch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/**
 * Whether a newer release of the launcher is out, from GitHub's public releases API over https,
 * without any sign-in. It is asked when the updates page opens ([check]) and otherwise at most
 * once a day, only on an unmetered network, when the launcher comes to the front ([checkIfDue]).
 * The launcher never downloads or installs itself: a newer release is only named, for Obtainium
 * or the release page to take over.
 *
 * The newest release's tag and when it was last asked are kept in [values] (nothing secret), so
 * what was found shows again after a restart without asking.
 */
class LauncherUpdates(
    private val http: OkHttpClient,
    private val values: KeyValues,
    private val versionCode: Long,
    private val scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
    private val address: String = LauncherRepo.LATEST,
) {
    private val _state = MutableStateFlow(kept())
    val state: StateFlow<ReleaseState> = _state

    // Guarded by this object, so two checks never run at once.
    private var asking = false

    /** Asks now, whatever the network, as the owner opened the page; a failure is shown. */
    fun check() = ask(shown = true)

    /** Asks if a day has passed since the last ask and the network is [unmetered]; a failure is not shown. */
    fun checkIfDue(unmetered: Boolean) {
        if (backgroundCheckDue(values.get(CHECKED_AT)?.toLongOrNull(), clock(), unmetered)) ask(shown = false)
    }

    private fun ask(shown: Boolean) {
        synchronized(this) {
            if (asking) return
            asking = true
        }
        values.put(CHECKED_AT, clock().toString())
        val before = _state.value
        if (shown) _state.value = ReleaseState.Checking
        scope.launch {
            try {
                val found = latest()
                found.release?.let { values.put(TAG, it.tag) }
                // A check the owner did not ask for leaves what was shown before when it fails.
                _state.value = if (shown || found !is ReleaseState.Failed) found else before
            } finally {
                synchronized(this@LauncherUpdates) { asking = false }
            }
        }
    }

    private suspend fun latest(): ReleaseState = try {
        val request = Request.Builder().url(address)
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .build()
        http.fetch(request) { reply ->
            when {
                reply.isSuccessful -> releaseState(parseRelease(reply.peekBody(ANSWER_LIMIT).string()), versionCode)
                reply.code == 404 -> ReleaseState.Failed("github has no release to compare with yet")
                reply.code == 403 || reply.code == 429 -> ReleaseState.Failed("github is turning checks away for now; try again later")
                else -> ReleaseState.Failed("github answered with an error")
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) {
        ReleaseState.Failed("github cannot be reached right now")
    }

    // What was found last time, as it stands against the running copy.
    private fun kept(): ReleaseState {
        val tag = values.get(TAG) ?: return ReleaseState.NotChecked
        return parseRelease("""{"tag_name":"${tag.replace("\"", "")}"}""")?.let { releaseState(it, versionCode) } ?: ReleaseState.NotChecked
    }

    private companion object {
        const val CHECKED_AT = "release_checked_at"
        const val TAG = "release_tag"

        /** Far more than GitHub's answer for one release; anything longer is cut, and then not read. */
        const val ANSWER_LIMIT = 1L shl 20
    }
}
