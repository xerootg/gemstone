package io.github.xerootg.gemstone.chats

import io.github.xerootg.gemstone.Screen

/** The most of a shared text read for a link: a link is short, and the rest is never kept. */
private const val MaxShared = 4096

/**
 * The form a text shared to "pin this conversation" opens: starting from the text's first
 * conversation link, or saying it held none. Nothing is saved until the owner names it and saves.
 */
fun sharedLinkForm(text: CharSequence?): Screen.ChatLinkForm {
    val link = findChatLink(text?.toString()?.take(MaxShared).orEmpty())
    return Screen.ChatLinkForm(null, shared = link.orEmpty(), sharedText = link == null)
}

/** One share, its own object whatever it holds, so two shares of one link each open the form. */
class Shared(val form: Screen.ChatLinkForm)
