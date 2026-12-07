package io.github.xerootg.gemstone.data

import io.github.xerootg.gemstone.data.HomeSection.Earbuds
import io.github.xerootg.gemstone.data.HomeSection.History
import io.github.xerootg.gemstone.data.HomeSection.New
import io.github.xerootg.gemstone.data.HomeSection.Pins
import io.github.xerootg.gemstone.data.HomeSection.Playing
import io.github.xerootg.gemstone.data.HomeSection.Today
import org.junit.Assert.assertEquals
import org.junit.Test

class HomeSectionsTest {
    @Test
    fun theDefaultOrderIsTheQuickListAsItAlwaysStoodWithTodayLast() {
        // Earbuds, what is playing, apps with notifications, pins, history: home before the
        // parts could be moved. Today came later, so it stands last and changes nothing above it.
        assertEquals(listOf(Earbuds, Playing, New, Pins, History, Today), HomeSections.DefaultOrder)
        assertEquals(listOf("earbuds", "playing", "new", "pins", "history", "today"), HomeSections.DefaultOrder.map { it.id })
    }

    @Test
    fun anOrderSavedBeforeTodayGetsItAfterHistoryAndOpen() {
        // The parts the owner placed keep their order; today joins after the part it follows by default.
        assertEquals(listOf(Pins, History, Today, New, Playing, Earbuds), HomeSections.order("pins,history,new,playing,earbuds"))
        assertEquals(HomeSections.DefaultOrder, HomeSections.order("earbuds,playing,new,pins,history"))
        // Folding saved then names only the parts it knew, so today starts open.
        assertEquals(setOf(History), HomeSections.folded("history"))
    }

    @Test
    fun nothingStoredIsTheDefaultOrderAllOpenNewestPerApp() {
        val values = SettingValues.read(emptyMap<String, Any>())
        assertEquals(HomeSections.DefaultOrder, values.homeOrder)
        assertEquals(emptySet<HomeSection>(), values.homeFolded)
        assertEquals(NotesView.NewestPerApp, values.notesView)
        assertEquals(HomeSections.DefaultOrder, HomeSections.order(""))
        assertEquals(HomeSections.DefaultOrder, HomeSections.order(null))
    }

    @Test
    fun anOrderReadsBackAsWritten() {
        val order = listOf(Pins, Today, History, New, Playing, Earbuds)
        assertEquals(order, HomeSections.order(HomeSections.encode(order)))
        val values = SettingValues.read(mapOf(SettingValues.KEY_HOME_ORDER to HomeSections.encode(order)))
        assertEquals(order, values.homeOrder)
    }

    @Test
    fun aPartTheStoredOrderLeavesOutComesBackAfterTheOneItFollowsByDefault() {
        // As a part added in a later version would be missing from an older setting.
        assertEquals(listOf(Earbuds, Pins, New, Playing, History, Today), HomeSections.order("pins,new,playing,history"))
        assertEquals(listOf(Earbuds, Pins, History, Today, Playing, New), HomeSections.order("pins,history,playing,new"))
        assertEquals(listOf(History, Today, Earbuds, Playing, New, Pins), HomeSections.order("history,earbuds"))
    }

    @Test
    fun unknownAndRepeatedNamesAreSkipped() {
        assertEquals(listOf(History, Today, Earbuds, Playing, New, Pins), HomeSections.order("history,weather,history,earbuds"))
        assertEquals(HomeSections.DefaultOrder, HomeSections.order("weather,clock"))
        assertEquals(setOf(New), HomeSections.folded("new,weather,new"))
    }

    @Test
    fun movingTakesAPartOnePlaceAndStopsAtEitherEnd() {
        val order = HomeSections.DefaultOrder
        assertEquals(listOf(Earbuds, Playing, Pins, New, History, Today), HomeSections.moved(order, Pins, -1))
        assertEquals(listOf(Earbuds, Playing, Pins, New, History, Today), HomeSections.moved(order, New, 1))
        assertEquals(order, HomeSections.moved(order, Earbuds, -1))
        assertEquals(order, HomeSections.moved(order, Today, 1))
        assertEquals(listOf(Today, Earbuds, Playing, New, Pins, History), HomeSections.moved(order, Today, -10))
    }

    @Test
    fun foldingTogglesOnePartAndReadsBack() {
        val one = HomeSections.toggled(emptySet(), New)
        assertEquals(setOf(New), one)
        val two = HomeSections.toggled(one, History)
        assertEquals(setOf(New, History), two)
        assertEquals(setOf(History), HomeSections.toggled(two, New))
        assertEquals(two, HomeSections.folded(HomeSections.encode(two)))
        assertEquals(two, SettingValues.read(mapOf(SettingValues.KEY_HOME_FOLDED to HomeSections.encode(two))).homeFolded)
        assertEquals(emptySet<HomeSection>(), HomeSections.folded(HomeSections.encode(emptySet())))
    }

    @Test
    fun theNotificationViewReadsBackAndAnythingElseIsNewestPerApp() {
        assertEquals(NotesView.GroupedByApp, SettingValues.read(mapOf(SettingValues.KEY_NOTES_VIEW to NotesView.GroupedByApp.id)).notesView)
        assertEquals(NotesView.NewestPerApp, SettingValues.read(mapOf(SettingValues.KEY_NOTES_VIEW to NotesView.NewestPerApp.id)).notesView)
        assertEquals(NotesView.NewestPerApp, SettingValues.read(mapOf(SettingValues.KEY_NOTES_VIEW to "stacked")).notesView)
        assertEquals(NotesView.NewestPerApp, SettingValues.read(mapOf(SettingValues.KEY_NOTES_VIEW to true)).notesView)
    }
}
