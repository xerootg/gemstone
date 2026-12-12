package io.github.xerootg.gemstone.chats

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.net.toUri

/**
 * The intents that open [target] on a tap, in the order they are tried: each of the app's
 * addresses held to the installed app [pkg], so the conversation opens there rather than in a
 * browser, then the plain web link to whichever app takes it, for an app that takes none of its
 * own links. Each starts a task of its own, as the launcher's is the home screen's.
 */
fun chatLinkIntents(target: ChatTarget, pkg: String): List<Intent> =
    appAddresses(target).map { view(it).setPackage(pkg) } + view(target.address).addCategory(Intent.CATEGORY_BROWSABLE)

private fun view(address: String) = Intent(Intent.ACTION_VIEW, address.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

/**
 * Opens [target] in [pkg] on the owner's tap, trying each of [chatLinkIntents] until one is taken;
 * false when none is. Nothing of the link is ever logged.
 */
fun openChatLink(context: Context, target: ChatTarget, pkg: String): Boolean = chatLinkIntents(target, pkg).any { intent ->
    try {
        context.startActivity(intent)
        true
    } catch (e: Exception) {
        Log.w("ChatLinks", "a conversation link was not taken (${e.javaClass.simpleName})")
        false
    }
}
