package io.github.xerootg.zunelauncher.updates

import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * Obtainium, the app that follows apps' own releases and installs their updates. It has no way
 * for another app to read what it follows or to start its checks, so the launcher only ever
 * hands it an app to add, through the link it offers for that: Obtainium then shows its own add
 * screen with the address filled in, and the owner decides there. For an app it already follows,
 * the same link opens that app's page in Obtainium instead.
 */
object Obtainium {
    /** Why an Obtainium entry is greyed. */
    const val NotInstalled = "needs Obtainium, which is not on this phone"

    /** The link that asks Obtainium to add the app whose source is [repository], a web address. */
    fun addLink(repository: String): String = "obtainium://add/$repository"

    /** Whether an app on the phone answers Obtainium's links. */
    fun installed(context: Context): Boolean =
        Intent(Intent.ACTION_VIEW, Uri.parse(addLink(PROBE))).resolveActivity(context.packageManager) != null

    /** Hands [repository] to Obtainium; false when it could not be opened. */
    fun add(context: Context, repository: String): Boolean = try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(addLink(repository))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (e: Exception) {
        false
    }

    // Any well-formed address will do to ask who answers the link.
    private const val PROBE = "https://github.com/"
}

/**
 * The GitHub repository [address] points into, as `https://github.com/<owner>/<name>`, or null
 * when it is not one: another host, no repository name, or names GitHub would not allow. A
 * trailing `.git`, a path within the repository, `www.` and plain http are set aside.
 */
fun githubRepository(address: String?): String? {
    val match = GitHubAddress.matchEntire(address?.trim() ?: return null) ?: return null
    val owner = match.groupValues[1]
    val name = match.groupValues[2].removeSuffix(".git")
    if (name.isEmpty() || name == "." || name == ".." || owner.startsWith("-")) return null
    return "https://github.com/$owner/$name"
}

private val GitHubAddress = Regex("""(?i)https?://(?:www\.)?github\.com/([A-Za-z0-9-]{1,39})/([A-Za-z0-9._-]{1,100})(?:[/?#].*)?""")
