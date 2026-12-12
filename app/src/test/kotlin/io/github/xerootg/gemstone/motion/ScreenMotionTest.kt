package io.github.xerootg.gemstone.motion

import androidx.compose.animation.core.LinearEasing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** The table of screen kinds: what each kind's parts do in each transition. */
class ScreenMotionTest {
    private fun Moves.all() = listOfNotNull(enterForward, exitForward, enterBack, exitBack)

    @Test
    fun aListArrivesAsOneBlockFromBehindOverTheWholeArrival() {
        val arrive = ScreenMotion.LibraryList.content.enterForward!!
        assertEquals(300f, arrive.away.z, 0f)
        assertEquals(65f, arrive.away.y, 0f)
        assertEquals(0, arrive.delay)
        assertNull(arrive.frames)
        assertSame(Settle.Standard, arrive.easing)
        assertEquals(GemMotion.frames(29), ScreenMotion.LibraryList.timing.forward)
    }

    @Test
    fun artistsAndGenresReturnFromBarelyInFrontAndOtherSectionsFromFurther() {
        assertEquals(-200f, ScreenMotion.SectionList.content.enterBack!!.away.z, 0f)
        assertEquals(-50f, ScreenMotion.ShallowSectionList.content.enterBack!!.away.z, 0f)
        // Both over the back time, and otherwise alike.
        assertEquals(ScreenMotion.SectionList.timing.back, ScreenMotion.ShallowSectionList.timing.back)
        assertEquals(GemMotion.frames(19), ScreenMotion.ShallowSectionList.timing.back)
        assertEquals(ScreenMotion.SectionList.content.enterForward, ScreenMotion.ShallowSectionList.content.enterForward)
        assertEquals(ScreenMotion.SectionList.content.exitBack, ScreenMotion.ShallowSectionList.content.exitBack)
    }

    @Test
    fun twistSectionsMoveOnlyInDepthAndNeverRiseOrSink() {
        for (kind in listOf(ScreenMotion.SectionList, ScreenMotion.ShallowSectionList)) {
            for (move in kind.content.all()) {
                assertEquals(0f, move.away.x, 0f)
                assertEquals(0f, move.away.y, 0f)
            }
            assertEquals(300f, kind.content.enterForward!!.away.z, 0f)
            assertEquals(-300f, kind.content.exitForward!!.away.z, 0f)
            assertEquals(200f, kind.content.exitBack!!.away.z, 0f)
            assertEquals(GemMotion.frames(29), kind.timing.forward)
        }
        // A plain list still rises as it arrives.
        assertEquals(65f, ScreenMotion.LibraryList.content.enterForward!!.away.y, 0f)
    }

    @Test
    fun theStripHoldsStillGoingDeeperAndFadesUpInPlaceOnReturn() {
        for (kind in listOf(ScreenMotion.SectionList, ScreenMotion.Pictures, ScreenMotion.StorePage, ScreenMotion.StoreChart, ScreenMotion.StoreApps)) {
            val strip = kind.stripMoves
            assertNull("$kind", strip.exitForward)
            val back = strip.enterBack!!
            assertEquals(Away(), back.away)
            assertSame(LinearEasing, back.easing)
            assertEquals(0, back.delay)
            // Over the whole back time.
            assertNull(back.frames)
            assertTrue(!back.early)
            // Arriving it still waits, then grows in on its own.
            val arrive = strip.enterForward!!
            assertEquals(13, arrive.delay)
            assertEquals(0f, arrive.away.z, 0f)
        }
        // The messaging page's strip appears once a return is over.
        assertEquals(Move.AtEnd, ScreenMotion.Messaging.stripMoves.enterBack)
    }

    @Test
    fun aSettingPageNeverRisesOrSinks() {
        for (move in ScreenMotion.SettingPage.content.all()) assertEquals(0f, move.away.y, 0f)
        assertEquals(300f, ScreenMotion.SettingPage.content.enterForward!!.away.z, 0f)
        assertEquals(200f, ScreenMotion.SettingPage.content.exitBack!!.away.z, 0f)
    }

    @Test
    fun aSettingPageIsGoneAtOnceGoingDeeperAndFadesUpLateOnReturn() {
        val page = ScreenMotion.SettingPage
        assertEquals(Move.Vanish, page.content.exitForward)
        val back = page.content.enterBack!!
        assertEquals(0.4f, back.away.opacity, 0f)
        assertSame(LinearEasing, back.easing)
        assertTrue(page.timing.fadesUpOnReturn)
    }

    @Test
    fun formsMoveExactlyAsSettingPagesDo() {
        assertEquals(ScreenMotion.SettingPage, ScreenMotion.Form)
    }

    @Test
    fun theSettingsListRisesButOtherwiseMovesAsASettingPage() {
        val list = ScreenMotion.SettingsList.content
        assertEquals(65f, list.enterForward!!.away.y, 0f)
        assertEquals(Move.Vanish, list.exitForward)
        assertEquals(ScreenMotion.SettingPage.content.enterBack, list.enterBack)
        assertTrue(ScreenMotion.SettingsList.timing.fadesUpOnReturn)
    }

    @Test
    fun theGenrePageArrivesCalmly() {
        val genre = ScreenMotion.GenrePage
        val title = genre.header!!.enterForward!!
        assertEquals(10f, title.away.y, 0f)
        assertEquals(50f, title.away.z, 0f)
        assertEquals(39, title.frames)
        assertEquals(GemMotion.frames(39), genre.timing.forward)
        // The list is hidden for 40 frames, then fades in over 14, all inside the arrival.
        val list = genre.content.enterForward!!
        assertEquals(40, list.delay)
        assertEquals(14, list.frames)
        assertEquals(Away(), list.away)
        assertEquals(GemMotion.frames(54), genre.timing.forward + genre.timing.settle)
        // Going back the list snaps out.
        assertEquals(Move.Vanish, genre.content.exitBack)
    }

    @Test
    fun anItemPageAndAGenrePageDifferOnlyInTheirArrival() {
        val item = ScreenMotion.ItemPage
        val genre = ScreenMotion.GenrePage
        assertNotEquals(item.header!!.enterForward, genre.header!!.enterForward)
        assertEquals(item.header!!.exitBack, genre.header!!.exitBack)
        assertEquals(item.content.exitForward, genre.content.exitForward)
        assertEquals(item.content.enterBack, genre.content.enterBack)
    }

    @Test
    fun homesQuickListOnlyFadesInPlaceAndDoesNotWaitOnReturn() {
        val quick = ScreenMotion.Home.strip!!
        assertEquals(Away(), quick.exitForward!!.away)
        assertNull(quick.exitForward!!.frames)
        val back = quick.enterBack!!
        assertTrue(back.early)
        assertEquals(Away(), back.away)
        assertEquals(19, back.frames)
        assertSame(Settle.Standard, back.easing)
    }

    @Test
    fun homesMenuFadesUpFromPartStrengthWithADeceleration() {
        val back = ScreenMotion.Home.content.enterBack!!
        assertEquals(0.4f, back.away.opacity, 0f)
        assertSame(Settle.Standard, back.easing)
        assertTrue(!back.early)
        assertTrue(ScreenMotion.Home.timing.fadesUpOnReturn)
    }

    @Test
    fun holdingStillGoingDeeperTakesAwayOnlyThatMove() {
        val still = ScreenMotion.LibraryList.content.stillLeavingForward()
        assertNull(still.exitForward)
        assertEquals(ScreenMotion.LibraryList.content.copy(exitForward = null), still)
        assertNull(ScreenMotion.StoreApps.content.exitForward)
        assertNull(ScreenMotion.StoreShelf.content.exitForward)
    }
}
