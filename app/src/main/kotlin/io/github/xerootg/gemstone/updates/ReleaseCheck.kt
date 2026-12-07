package io.github.xerootg.gemstone.updates

import kotlinx.serialization.SerialName
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** This project on GitHub: its address, which Obtainium follows, and where its releases are. */
object LauncherRepo {
    const val ADDRESS = "https://github.com/xerootg/gemstone"

    /** GitHub's public API for the newest release; read without any sign-in. */
    const val LATEST = "https://api.github.com/repos/xerootg/gemstone/releases/latest"

    /**
     * SHA-256 of the certificate releases are signed with, lower-case hex. A copy signed with
     * another key (one built at home) cannot be replaced by a release without uninstalling it.
     */
    const val RELEASE_SIGNER = "df56c5787eab3959e838670543de0a59da0ce2fec420f4ea35d2dfc65be6af0e"

    fun releasePage(tag: String): String = "$ADDRESS/releases/tag/$tag"
}

/**
 * A release of the launcher: its tag `v<series>.<build>`, the version name after the "v", and
 * the version code, which is the build number times [CODE_STEP]. [page] is its page on GitHub, made from the tag
 * rather than taken from the answer, so nothing but this project's own release page is opened.
 */
data class Release(val tag: String, val versionName: String, val versionCode: Long) {
    val page: String get() = LauncherRepo.releasePage(tag)
}

/** What the release check found; each is one line on the updates page. */
sealed interface ReleaseState {
    data object NotChecked : ReleaseState
    data object Checking : ReleaseState

    /** A release newer than the running copy. */
    data class Newer(val release: Release) : ReleaseState

    /** The running copy is the newest release, or newer than it ([ahead]). */
    data class Current(val release: Release, val ahead: Boolean) : ReleaseState
    data class Failed(val line: String) : ReleaseState
}

/** The release a state names, when it names one. */
val ReleaseState.release: Release?
    get() = when (this) {
        is ReleaseState.Newer -> release
        is ReleaseState.Current -> release
        else -> null
    }

/**
 * The release named by GitHub's answer for the newest release, or null when the answer is not
 * one this version can read: not JSON, no tag, or a tag not of the form the release workflow
 * gives (`v` then two numbers for the series, then the build number), or a draft.
 */
fun parseRelease(json: String): Release? {
    val answer = try {
        ReleaseJson.decodeFromString(LatestRelease.serializer(), json)
    } catch (e: SerializationException) {
        return null
    } catch (e: IllegalArgumentException) {
        return null
    }
    if (answer.draft) return null
    val match = Tag.matchEntire(answer.tag ?: return null) ?: return null
    val build = match.groupValues[2].toLongOrNull() ?: return null
    return Release(answer.tag, match.groupValues[1], build * CODE_STEP)
}

/** What [answer] (GitHub's reply, or null when it could not be read) says against the running [versionCode]. */
fun releaseState(answer: Release?, versionCode: Long): ReleaseState = when {
    answer == null -> ReleaseState.Failed(Unreadable)
    answer.versionCode > versionCode -> ReleaseState.Newer(answer)
    else -> ReleaseState.Current(answer, ahead = answer.versionCode < versionCode)
}

/**
 * Whether the check that is not asked for (on coming back to the launcher) should run: only on
 * an unmetered network, and at most once a day. A clock set back past the last check counts as
 * due, so a wrong date cannot stop checks for good.
 */
fun backgroundCheckDue(lastChecked: Long?, now: Long, unmetered: Boolean): Boolean =
    unmetered && (lastChecked == null || now - lastChecked >= DAY_MS || now < lastChecked)

const val DAY_MS = 24L * 60 * 60 * 1000

/**
 * A release's version code is its build number times this, as the release workflow sets it. The
 * codes between two releases are left for builds made elsewhere from the same code, so such a
 * build is newer than the release it follows and older than the next one.
 */
const val CODE_STEP = 10L

/** Why an answer that came is not used. */
internal const val Unreadable = "github's answer could not be read"

// The parts of GitHub's answer that are read; the rest is passed over.
@Serializable
private class LatestRelease(@SerialName("tag_name") val tag: String? = null, val draft: Boolean = false)

private val ReleaseJson = Json { ignoreUnknownKeys = true }

private val Tag = Regex("""v((?:0|[1-9][0-9]{0,8})\.(?:0|[1-9][0-9]{0,8})\.([1-9][0-9]{0,16}))""")
