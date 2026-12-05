package io.github.xerootg.zunelauncher.settings

import androidx.compose.foundation.layout.Box
import io.github.xerootg.zunelauncher.ui.hangFrom
import io.github.xerootg.zunelauncher.ui.scrollBar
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
import io.github.xerootg.zunelauncher.R
import io.github.xerootg.zunelauncher.motion.zuneMotion
import io.github.xerootg.zunelauncher.ui.LocalPalette
import io.github.xerootg.zunelauncher.ui.ZuneScreen
import io.github.xerootg.zunelauncher.ui.ZuneText
import io.github.xerootg.zunelauncher.ui.ZuneType
import io.github.xerootg.zunelauncher.ui.zuneUnits

/**
 * An information page: plain lines of text that cannot be tapped. The main fact is large and
 * bold, the one under it dimmed, then a paragraph. The panel scrolls only so that a short
 * screen or a phone turned on its side can still reach all of it.
 */
@Composable
fun AboutPage() {
    val context = LocalContext.current
    val palette = LocalPalette.current
    val version = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName }
    ZuneScreen(SettingPage.About.title, contentMotion = { zuneMotion(SettingPageMoves) }) {
        val scroll = rememberScrollState()
        Column(
            Modifier
                .fillMaxSize()
                .scrollBar(scroll)
                .verticalScroll(scroll)
                .navigationBarsPadding()
                .padding(start = zuneUnits(8f), end = zuneUnits(4f)),
        ) {
            // Each line placed by its baseline: the main fact's line box at the top, the line
            // under it 23 lower and the paragraph 65 lower, whatever the faces put below them.
            Box {
                ZuneText(stringResource(R.string.app_name).lowercase(), ZuneType.InfoMain, Modifier.hangFrom(0f, ZuneType.InfoMain))
                ZuneText("version $version", ZuneType.SettingLine, Modifier.hangFrom(23f, ZuneType.SettingLine), color = palette.text.copy(alpha = 0.6f))
                ZuneText(
                    "free software under the GNU GPL v3. the Selawik font is used under the SIL Open Font License. " +
                        "YouTube Music songs are played with NewPipe Extractor (GPL v3), and its client and sign-in follow InnerTune and Metrolist (both GPL v3). " +
                        "AirPods and Beats are read the way CAPod (GPL v3) reads them.",
                    ZuneType.InfoBody,
                    Modifier.hangFrom(65f, ZuneType.InfoBody),
                    maxLines = Int.MAX_VALUE,
                )
            }
            Spacer(Modifier.height(zuneUnits(SettingsTail)))
        }
    }
}
