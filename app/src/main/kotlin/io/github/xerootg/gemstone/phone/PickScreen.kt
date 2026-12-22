package io.github.xerootg.gemstone.phone

import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.platform.LocalContext
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.ui.GemList
import io.github.xerootg.gemstone.ui.GemRow
import io.github.xerootg.gemstone.ui.GemScreen
import io.github.xerootg.gemstone.ui.Status
import io.github.xerootg.gemstone.ui.StripTop

/**
 * Who a speed dial slot is given to: the launcher's contacts, each row with its numbers under the
 * name, and a tap giving the first of them the next empty slot. Nothing here calls anyone.
 */
@Composable
internal fun PickScreen(app: GemApp, done: () -> Unit) {
    val phone = app.phone
    val context = LocalContext.current
    val directory by phone.directory.collectAsState()
    val slots by phone.speedDial.collectAsState()
    GemScreen("who is this?", contentTop = StripTop) {
        GemList {
            if (directory.isEmpty()) {
                item(key = "none") {
                    Status("no contacts to read: the launcher needs its contacts allowed to fill a slot")
                }
                item(key = "contacts app") {
                    GemRow("open the contacts app", detail = "where the whole of them lives") {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, ContactsContract.Contacts.CONTENT_URI)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    }
                }
            }
            items(directory, key = { it.name }) { entry ->
                val numbers = entry.numbers.ifEmpty { listOf("" to "") }
                GemRow(
                    title = entry.name,
                    detail = numbers.joinToString(" \u00b7 ") { (label, number) -> "$label $number" },
                    enabled = slots.size < SpeedDialRules.MOST,
                    clickLabel = "add to speed dial",
                ) {
                    val (label, number) = numbers.first()
                    phone.addSpeedSlot(SpeedSlot(entry.name, label.ifBlank { "phone" }, number))
                    done()
                }
            }
        }
    }
}
