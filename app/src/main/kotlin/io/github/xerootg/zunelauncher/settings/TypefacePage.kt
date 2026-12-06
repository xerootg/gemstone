package io.github.xerootg.zunelauncher.settings

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import io.github.xerootg.zunelauncher.ZuneApp
import io.github.xerootg.zunelauncher.data.OwnFonts
import io.github.xerootg.zunelauncher.ui.FaceSlot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException

/**
 * The typeface page: the bundled typeface or the owner's own font files, then a row for each
 * weight the launcher draws with, naming the file picked for it, and a row that deletes them.
 * A weight left empty is drawn from the nearest one picked. Picking a file copies it into the
 * launcher's own storage once it is known to be a font Android can load; anything else is
 * refused with a line, and nothing changes.
 */
@Composable
internal fun ColumnScope.TypefaceSettings(app: ZuneApp) {
    val prefs = app.prefs
    val fonts = app.ownFonts
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var refused by remember { mutableStateOf<String?>(null) }
    // Kept if the launcher is recreated while the picker is open.
    var picking by rememberSaveable { mutableStateOf<FaceSlot?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val slot = picking ?: return@rememberLauncherForActivityResult
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val bytes = withContext(Dispatchers.IO) { readFont(context, uri) }
            refused = when {
                bytes == null -> "that file could not be read, so nothing changed."
                fonts.add(slot, bytes) == OwnFonts.Added.NotAFont -> "that file is not a font android can load, so nothing changed."
                else -> null
            }
        }
    }

    val stored = fonts.stored
    if (prefs.ownFonts) {
        when {
            fonts.broken -> SettingHint("one of your fonts can no longer be loaded, so selawik is in use. pick it again or remove these fonts.")
            stored.isEmpty() -> SettingHint("no fonts are picked yet, so selawik is in use.")
        }
    }
    Choices(TypefaceChoices, prefs.ownFonts, prefs::chooseOwnFonts)

    SettingHint("your fonts", Modifier.semantics { heading() }, top = 24f)
    SettingHint("a truetype or opentype file for each weight, from your phone. a weight left empty uses the nearest one picked.", top = 4f)
    refused?.let { SettingHint(it, top = 4f) }
    for (slot in FaceSlot.entries) {
        val font = stored[slot]
        val line = when {
            font == null -> FaceSlot.nearest(slot, stored.keys)?.let { "empty, so ${it.label} is used." } ?: "empty."
            font.info == null -> "this file can no longer be loaded."
            else -> font.info.label
        }
        SettingRow(slot.label, detail = line, clickLabel = "pick a font file") {
            picking = slot
            pick.launch(FontTypes)
        }
    }
    SettingRow(
        "remove these fonts",
        blocked = if (stored.isEmpty()) "no fonts are stored." else null,
        clickLabel = "delete the copies of your fonts",
    ) {
        refused = null
        fonts.removeAll()
    }
}

/**
 * What the picker offers. Phones label font files inconsistently, often as plain binary data,
 * so that is offered too: whatever is picked is checked before it is kept.
 */
private val FontTypes = arrayOf(
    "font/ttf",
    "font/otf",
    "font/sfnt",
    "application/x-font-ttf",
    "application/x-font-otf",
    "application/font-sfnt",
    "application/vnd.ms-opentype",
    "application/octet-stream",
)

/** The largest font file taken; anything bigger is refused rather than read into memory. */
private const val MaxFontBytes = 48 * 1024 * 1024

/** The picked file's bytes, or null when it cannot be read or is too large to be a font. */
private fun readFont(context: Context, uri: Uri): ByteArray? = try {
    context.contentResolver.openInputStream(uri)?.use { input ->
        val out = ByteArrayOutputStream()
        val chunk = ByteArray(64 * 1024)
        while (out.size() <= MaxFontBytes) {
            val read = input.read(chunk)
            if (read < 0) break
            out.write(chunk, 0, read)
        }
        out.takeIf { it.size() <= MaxFontBytes }?.toByteArray()
    }
} catch (_: IOException) {
    null
} catch (_: SecurityException) {
    null
}
