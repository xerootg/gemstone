package io.github.xerootg.gemstone.ui

import android.app.Application
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** A tapped word hands the header its place on the screen, one line of it, under its own key. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class HeroWordTest {
    private val style = TextStyle(fontSize = 20.sp, lineHeight = 20.sp)

    /** Lays out a block [lines] lines of [style] tall at 30, 200 dp and returns its word and one line's height in pixels. */
    private fun layOut(lines: Int): Pair<HeroWord, Float> {
        val word = HeroWord("account")
        var line = 0f
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            controller.get().setContent {
                line = with(LocalDensity.current) { style.lineHeight.toPx() }
                val tall = with(LocalDensity.current) { (line * lines).toDp() }
                Box(Modifier.offset(30.dp, 200.dp).size(120.dp, tall).heroWord(word, style))
            }
            shadowOf(Looper.getMainLooper()).idle()
        } finally {
            controller.pause().stop().destroy()
        }
        return word to line
    }

    @Test
    fun beforeItIsLaidOutTheWordHasNoPlace() {
        assertNull(HeroWord("account").origin().bounds)
    }

    @Test
    fun aOneLineWordGivesItsWholePlace() {
        val (word, line) = layOut(1)
        val bounds = word.origin().bounds!!
        assertEquals(line, bounds.height, 1f)
        assertEquals("account", word.origin().key)
    }

    @Test
    fun aWrappedWordGivesItsFirstLineOnly() {
        val (word, line) = layOut(3)
        val bounds = word.origin().bounds!!
        assertEquals(line, bounds.height, 1f)
        // The first line is the top of the block, where the header starts from.
        val one = layOut(1).first.origin().bounds!!
        assertEquals(one.top, bounds.top, 1f)
        assertEquals(one.left, bounds.left, 1f)
    }
}
