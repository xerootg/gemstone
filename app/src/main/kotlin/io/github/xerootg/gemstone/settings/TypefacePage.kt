package io.github.xerootg.gemstone.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.data.OwnFonts
import io.github.xerootg.gemstone.ui.FaceSlot
import io.github.xerootg.gemstone.ui.Explain
import io.github.xerootg.gemstone.ui.GroupGap
import io.github.xerootg.gemstone.ui.Heading
import kotlinx.coroutines.launch
import io.github.xerootg.gemstone.ui.SettingRow

/**
 * The typeface page: the bundled typeface or the owner's own font files, then a row for each
 * weight the launcher draws with, naming the file picked for it, and a row that deletes them.
 * A weight left empty is drawn from the nearest one picked. Picking a file copies it into the
 * launcher's own storage once it is known to be a font Android can load; anything else is
 * refused with a line, and nothing changes. Picking a file does not by itself switch to the
 * owner's fonts: that stays the choice at the top.
 */
@Composable
internal fun ColumnScope.TypefaceSettings(app: GemApp) {
    val prefs = app.prefs
    val fonts = app.ownFonts
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var refused by remember { mutableStateOf<String?>(null) }
    // Kept if the launcher is recreated while the picker is open.
    var picking by rememberSaveable { mutableStateOf<FaceSlot?>(null) }
    // Read here too, so the page names the stored files when the bundled typeface is in use.
    LaunchedEffect(fonts) { fonts.load() }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val slot = picking ?: return@rememberLauncherForActivityResult
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            refused = when (fonts.add(slot) { context.contentResolver.openInputStream(uri) }) {
                OwnFonts.Added.Unreadable -> "that file could not be read or copied, or is too large to be a font, so nothing changed."
                OwnFonts.Added.NotAFont -> "that file is not a font android can load, so nothing changed."
                OwnFonts.Added.Kept -> null
            }
        }
    }

    val stored = fonts.stored
    if (prefs.ownFonts && fonts.ready) {
        when {
            fonts.broken -> Explain("one of your fonts can no longer be loaded, so selawik is in use. pick it again or remove these fonts.")
            stored.isEmpty() -> Explain("no fonts are picked yet, so selawik is in use.")
        }
    }
    Choices(TypefaceChoices, prefs.ownFonts, prefs::chooseOwnFonts)

    Heading("your fonts", gap = GroupGap)
    Explain("a truetype or opentype file for each weight, from your phone. a weight left empty uses the nearest one picked.", top = 4f)
    // Read out when it appears, as the owner arrives back from the picker to find it.
    refused?.let { Explain(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, top = 4f) }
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
        scope.launch { fonts.removeAll() }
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
