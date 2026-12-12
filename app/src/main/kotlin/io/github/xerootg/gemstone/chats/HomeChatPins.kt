package io.github.xerootg.gemstone.chats

import io.github.xerootg.gemstone.data.Pin
import io.github.xerootg.gemstone.data.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Home's own pins for conversation links. The pins are screen state, changed on the main thread
 * only. An edited link renames its pin, so a pin whose link later goes names it as last saved.
 */
class HomeChatPins(private val prefs: Prefs) : ChatPins {
    override suspend fun pinned(link: ChatLink, adding: Boolean) = withContext(Dispatchers.Main) {
        val pin = chatPin(link)
        if (adding) {
            if (!prefs.isPinned(pin)) prefs.togglePin(pin)
        } else {
            prefs.updatePins { if (it is Pin.ChatLink && it.id == link.id) pin else it }
        }
    }

    override suspend fun unpinned(id: String) = withContext(Dispatchers.Main) {
        prefs.pins.filter { it is Pin.ChatLink && it.id == id }.forEach(prefs::unpin)
    }
}
