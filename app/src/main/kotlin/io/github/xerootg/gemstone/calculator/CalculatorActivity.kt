package io.github.xerootg.gemstone.calculator

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.remember
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import io.github.xerootg.gemstone.GemApp
import io.github.xerootg.gemstone.GemShell
import io.github.xerootg.gemstone.applyGemBars
import io.github.xerootg.gemstone.holdFirstFrameUntil
import io.github.xerootg.gemstone.motion.LocalBack
import io.github.xerootg.gemstone.motion.LocalFinish
import io.github.xerootg.gemstone.ui.OverlayState
import kotlinx.coroutines.launch

/**
 * The calculator as an app of its own: its own entry in the apps list and in recent apps, and
 * the app Android opens as the calculator. It draws in the launcher's look, and back leaves it.
 */
class CalculatorActivity : ComponentActivity() {
    private val app get() = application as GemApp

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (app.prefs.ownFonts) {
            lifecycleScope.launch { app.ownFonts.load() }
            holdFirstFrameUntil { app.ownFonts.ready }
        }
        setContent {
            GemShell(
                app,
                remember { OverlayState() },
                ::applyGemBars,
                LocalBack provides ::finish,
                LocalFinish provides ::finish,
            ) {
                CalculatorScreen()
            }
        }
    }

    // The tilt follows whichever window of the launcher is in front, as the launcher's own does.
    override fun onResume() {
        super.onResume()
        app.tilt.resume(ContextCompat.getDisplayOrDefault(this))
    }

    override fun onPause() {
        app.tilt.pause()
        super.onPause()
    }

    override fun onStop() {
        app.tilt.stop()
        super.onStop()
    }
}
