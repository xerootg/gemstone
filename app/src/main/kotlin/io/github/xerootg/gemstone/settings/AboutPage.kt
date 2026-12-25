package io.github.xerootg.gemstone.settings

import androidx.compose.foundation.layout.Box
import io.github.xerootg.gemstone.ui.Dimmed
import io.github.xerootg.gemstone.ui.hangFrom
import io.github.xerootg.gemstone.ui.scrollBar
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.xerootg.gemstone.R
import io.github.xerootg.gemstone.ui.LocalPalette
import io.github.xerootg.gemstone.ui.GemScreen
import io.github.xerootg.gemstone.ui.GemText
import io.github.xerootg.gemstone.ui.GemType
import io.github.xerootg.gemstone.ui.gemUnits
import io.github.xerootg.gemstone.ui.SettingsTail

/**
 * An information page: plain lines of text that cannot be tapped. The main fact is large and
 * bold, the one under it dimmed, then a paragraph, all below a slot kept for a picture at the
 * top, which also keeps the main fact clear of the header's lower strokes. The panel scrolls
 * only so that a short screen or a phone turned on its side can still reach all of it.
 */
// The slot at the top of an information page for its picture, and the gap under it, in units.
private const val PictureSlot = 50f
private const val PictureGap = 26f

@Composable
fun AboutPage() {
    val context = LocalContext.current
    val palette = LocalPalette.current
    // A build may carry no version name; then the line names none rather than reading "null".
    val version = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName?.let { "version $it" } ?: "no version name" }
    GemScreen(SettingPage.About.title) {
        val scroll = rememberScrollState()
        Column(
            Modifier
                .fillMaxSize()
                .scrollBar(scroll)
                .verticalScroll(scroll)
                .navigationBarsPadding()
                .padding(start = gemUnits(8f), end = gemUnits(4f)),
        ) {
            Spacer(Modifier.height(gemUnits(PictureSlot + PictureGap)))
            // Each line placed by its baseline in its row, whatever the faces put below them: the
            // main fact's 21-unit row, then the dimmed line's 19-unit row, then 17 units on, the
            // paragraph. Set tight, the first two lines' boxes rise a little into their rows.
            Box {
                GemText(stringResource(R.string.app_name).lowercase(), GemType.InfoMain, Modifier.hangFrom(-8f, GemType.InfoMain))
                GemText(version, GemType.SettingLine, Modifier.hangFrom(15f, GemType.SettingLine), color = palette.text.copy(alpha = Dimmed))
                GemText(
                    "free software under the GNU GPL v3. the Selawik font is used under the SIL Open Font License. " +
                        "YouTube Music songs are played with NewPipe Extractor (GPL v3), and its client and sign-in follow InnerTune and Metrolist (both GPL v3). " +
                        "the settings export is sealed with Bouncy Castle's Argon2id (MIT licence). " +
                        "AirPods and Beats are read the way CAPod (GPL v3) reads them, and their connection opened the way CAPod opens it, after LSPosed's AndroidHiddenApiBypass (Apache 2.0).",
                    GemType.InfoBody,
                    Modifier.hangFrom(57f, GemType.InfoBody),
                    maxLines = Int.MAX_VALUE,
                )
            }
            Spacer(Modifier.height(gemUnits(SettingsTail)))
        }
    }
}
