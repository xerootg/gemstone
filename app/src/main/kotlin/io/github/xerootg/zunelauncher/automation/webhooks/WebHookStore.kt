package io.github.xerootg.zunelauncher.automation.webhooks

import io.github.xerootg.zunelauncher.automation.SealedList
import io.github.xerootg.zunelauncher.sources.KeyValues
import io.github.xerootg.zunelauncher.sources.SecretBox
import kotlinx.coroutines.flow.StateFlow
import java.util.UUID

/**
 * The owner's web hooks, in their order, kept sealed: a hook's address, headers and body are
 * never written in plain text. Its name is sealed here too, but a hook pinned to home has its
 * name kept with the pin, in plain preferences like every other pin. How the list is opened,
 * changed and kept while unreadable is [SealedList]'s.
 */
class WebHookStore(
    values: KeyValues,
    box: SecretBox,
    newId: () -> String = { UUID.randomUUID().toString() },
) : SealedList<WebHook>(values, box, KEY, WebHook.serializer(), WebHook::id, { hook, id -> hook.copy(id = id) }, newId) {
    /** The hooks, null until [load]. */
    val hooks: StateFlow<List<WebHook>?> get() = items

    companion object {
        /** The preference the sealed list is kept under. */
        const val KEY = "webhooks"

        /** The line for a kept list that cannot be read. */
        const val UNREADABLE = "the saved web hooks could not be read on this phone"
    }
}
