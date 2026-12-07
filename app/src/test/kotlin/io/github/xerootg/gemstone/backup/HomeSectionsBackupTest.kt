package io.github.xerootg.gemstone.backup

import io.github.xerootg.gemstone.data.HomeSection
import io.github.xerootg.gemstone.data.HomeSections
import io.github.xerootg.gemstone.data.NotesView
import io.github.xerootg.gemstone.data.SettingValues
import org.junit.Assert.assertEquals
import org.junit.Test

/** Home's quick list layout travels with the rest of the settings, and an export from before it existed still imports. */
class HomeSectionsBackupTest {
    private val passphrase = "correct horse battery staple".toCharArray()

    private val order = listOf(HomeSection.Pins, HomeSection.Today, HomeSection.New, HomeSection.History, HomeSection.Playing, HomeSection.Earbuds)
    private val folded = setOf(HomeSection.History, HomeSection.Earbuds)

    private fun laidOut(packageName: String) = Install(packageName).apply {
        settings.map[SettingValues.KEY_HOME_ORDER] = HomeSections.encode(order)
        settings.map[SettingValues.KEY_HOME_FOLDED] = HomeSections.encode(folded)
        settings.map[SettingValues.KEY_NOTES_VIEW] = NotesView.GroupedByApp.id
    }

    private fun move(from: Install, to: Install) {
        val restore = to.backup.open(from.backup.export(passphrase, FastKdf).bytes, passphrase) as Restore.Ready
        to.backup.stage(restore.snapshot)
        to.backup.applyStaged()
    }

    @Test
    fun `the order, the folded parts and the notification view come across`() {
        val new = Install("b")
        move(laidOut("a"), new)
        val values = SettingValues.read(new.settings.read())
        assertEquals(order, values.homeOrder)
        assertEquals(folded, values.homeFolded)
        assertEquals(NotesView.GroupedByApp, values.notesView)
    }

    @Test
    fun `an export without them imports as the defaults, over a layout already set here`() {
        val old = Install("a").apply { settings.map[SettingValues.KEY_THEME] = SettingValues.THEME_DARK }
        val new = laidOut("b")
        move(old, new)
        val values = SettingValues.read(new.settings.read())
        assertEquals(SettingValues.THEME_DARK, values.theme)
        assertEquals(HomeSections.DefaultOrder, values.homeOrder)
        assertEquals(emptySet<HomeSection>(), values.homeFolded)
        assertEquals(NotesView.NewestPerApp, values.notesView)
    }

    @Test
    fun `an export made by an earlier version imports with home as it always was`() {
        val file = javaClass.getResourceAsStream("/backup/before-rename.bin")!!.use { it.readBytes() }
        val new = laidOut("io.github.xerootg.gemstone")
        val restore = new.backup.open(file, "fixture passphrase".toCharArray()) as Restore.Ready
        new.backup.stage(restore.snapshot)
        new.backup.applyStaged()
        val values = SettingValues.read(new.settings.read())
        assertEquals(HomeSections.DefaultOrder, values.homeOrder)
        assertEquals(emptySet<HomeSection>(), values.homeFolded)
        assertEquals(NotesView.NewestPerApp, values.notesView)
    }
}
