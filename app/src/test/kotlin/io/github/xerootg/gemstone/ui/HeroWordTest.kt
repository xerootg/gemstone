package io.github.xerootg.gemstone.ui

import android.app.Application
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
    // A line height well under the face's own: one line's box is then taller than the line height.
    private val style = TextStyle(fontSize = 20.sp, lineHeight = 12.sp)
    private var line = 0f

    /** Lays out [text] in [style] at 30, 200 dp and returns its word and the box the text took. */
    private fun layOut(text: String): Pair<HeroWord, Rect> {
        val word = HeroWord("account")
        var box = Rect.Zero
        line = 0f
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            controller.get().setContent {
                line = with(LocalDensity.current) { style.lineHeight.toPx() }
                Box(Modifier.offset(30.dp, 200.dp)) {
                    BasicText(text, Modifier.onGloballyPositioned { box = it.rootRect() }.heroWord(word), style, maxLines = 3)
                }
            }
            shadowOf(Looper.getMainLooper()).idle()
        } finally {
            controller.pause().stop().destroy()
        }
        return word to box
    }

    @Test
    fun beforeItIsLaidOutTheWordHasNoPlace() {
        assertNull(HeroWord("account").origin().bounds)
    }

    @Test
    fun aOneLineWordGivesItsWholePlaceWhateverTheLineHeight() {
        val (word, box) = layOut("account")
        // The case that matters: cut to the line height, the word would lose its foot.
        assertTrue("${box.height} is not over $line", box.height > line + 1f)
        assertEquals(box, word.origin().bounds)
        assertEquals("account", word.origin().key)
    }

    @Test
    fun aWrappedWordGivesItsFirstLineOnly() {
        val (word, box) = layOut("one\ntwo\nthree")
        val bounds = word.origin().bounds!!
        val one = layOut("one").second
        // The first line is the top of the block, where the header starts from, and one line tall.
        assertEquals(box.top, bounds.top, 1f)
        assertEquals(box.left, bounds.left, 1f)
        assertTrue("${bounds.height} is not under ${box.height}", bounds.height < box.height * 0.6f)
        assertEquals(one.height, bounds.height, one.height * 0.5f)
    }
}
