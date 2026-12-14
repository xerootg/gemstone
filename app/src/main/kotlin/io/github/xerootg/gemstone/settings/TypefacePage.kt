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
import io.github.xerootg.gemstone.firmware.ZuneFirmwareFonts
import io.github.xerootg.gemstone.ui.Explain
import io.github.xerootg.gemstone.ui.FaceSlot
import io.github.xerootg.gemstone.ui.GroupGap
import io.github.xerootg.gemstone.ui.Heading
import io.github.xerootg.gemstone.ui.SettingRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The typeface page: the bundled typeface or the owner's own font files, a direct importer for
 * the Zune HD firmware package, then a row for each weight the launcher draws with, naming the
 * file picked for it, and a row that deletes them. A weight left empty is drawn from the nearest
 * one picked. Importing from a Zune HD firmware extracts all six weights, verifies their SHA-256
 * hashes, stores them privately and switches to them immediately.
 */
@Composable
internal fun ColumnScope.TypefaceSettings(app: GemApp) {
    val prefs = app.prefs
    val fonts = app.ownFonts
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var refused by remember { mutableStateOf<String?>(null) }
    var firmwareStatus by remember { mutableStateOf<String?>(null) }
    var importing by remember { mutableStateOf(false) }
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
    val pickFirmware = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            importing = true
            refused = null
            firmwareStatus = null
            try {
                val workDir = File(context.cacheDir, "firmware")
                val extracted = withContext(Dispatchers.IO) {
                    ZuneFirmwareFonts.extract(workDir) { context.contentResolver.openInputStream(uri) }
                }
                firmwareStatus = when (extracted) {
                    ZuneFirmwareFonts.Result.Unreadable ->
                        "that file could not be read or is too large, so nothing changed."
                    is ZuneFirmwareFonts.Result.InvalidFirmware ->
                        "not a valid zune hd firmware (${extracted.reason}; sha-256 ${extracted.sha256.take(16)}…), so nothing changed."
                    is ZuneFirmwareFonts.Result.MissingFonts ->
                        "missing fonts (${extracted.missing.joinToString(", ")}; sha-256 ${extracted.sha256.take(16)}…), so nothing changed."
                    is ZuneFirmwareFonts.Result.Ready -> {
                        when (fonts.replaceAll(extracted.fonts.mapValues { it.value.bytes })) {
                            OwnFonts.Added.Kept -> {
                                prefs.chooseOwnFonts(true)
                                formatImportSuccess(extracted)
                            }
                            OwnFonts.Added.NotAFont ->
                                "extracted fonts could not be loaded by android, so nothing changed."
                            OwnFonts.Added.Unreadable ->
                                "extracted fonts could not be saved, so nothing changed."
                        }
                    }
                }
            } finally {
                importing = false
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

    Heading("zune hd firmware", gap = GroupGap)
    SettingRow(
        "import from zune hd firmware",
        blocked = if (importing) "reading firmware and extracting fonts…" else null,
        detail = "${ZuneFirmwareFonts.EXPECTED_CAB_NAME} (${ZuneFirmwareFonts.EXPECTED_VERSION}) or ${ZuneFirmwareFonts.EXPECTED_EXT_NAME}",
        clickLabel = "pick a zune hd firmware file",
    ) {
        pickFirmware.launch(FirmwareTypes)
    }
    firmwareStatus?.let { Explain(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, top = 4f) }
    Explain(
        "${ZuneFirmwareFonts.EXPECTED_VERSION} ${ZuneFirmwareFonts.EXPECTED_CAB_NAME}\n" +
            "${ZuneFirmwareFonts.EXPECTED_CAB_SHA256}\n" +
            "${ZuneFirmwareFonts.EXPECTED_VERSION} ${ZuneFirmwareFonts.EXPECTED_EXT_NAME}\n" +
            "${ZuneFirmwareFonts.EXPECTED_EXT_SHA256}",
        top = 4f,
    )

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
        SettingRow(
            slot.label,
            blocked = if (importing) "waiting for firmware import." else null,
            detail = line,
            clickLabel = "pick a font file",
        ) {
            picking = slot
            pick.launch(FontTypes)
        }
    }
    SettingRow(
        "remove these fonts",
        blocked = when {
            importing -> "waiting for firmware import."
            stored.isEmpty() -> "no fonts are stored."
            else -> null
        },
        clickLabel = "delete the copies of your fonts",
    ) {
        refused = null
        firmwareStatus = null
        scope.launch { fonts.removeAll() }
    }
}

internal fun formatImportSuccess(result: ZuneFirmwareFonts.Result.Ready): String {
    val short = result.firmwareSha256.take(16)
    return when {
        result.matchedVersion != null && result.allFontHashesMatch ->
            "imported 6 fonts from zune hd ${result.matchedVersion} (sha-256 verified)."
        result.allFontHashesMatch ->
            "imported 6 fonts (font sha-256 verified; file sha-256 $short…)."
        else ->
            "imported 6 fonts (sha-256 did not match ${ZuneFirmwareFonts.EXPECTED_VERSION}; file sha-256 $short…)."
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

/** Firmware packages (`.cab`, `.bin`) are labelled inconsistently across Android file providers. */
private val FirmwareTypes = arrayOf("*/*")
