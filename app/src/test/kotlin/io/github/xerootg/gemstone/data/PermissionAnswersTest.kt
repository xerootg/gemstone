package io.github.xerootg.gemstone.data

import android.app.Application
import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class PermissionAnswersTest {
    private fun file(name: String) = RuntimeEnvironment.getApplication().getSharedPreferences(name, Context.MODE_PRIVATE)

    @Test
    fun marksKeptInTheSettingsFileMoveToTheirOwnFile() {
        val settings = file(StoredFiles.SETTINGS)
        val store = file(StoredFiles.PERMISSION_ANSWERS)
        settings.edit().putBoolean("asked:contacts", true).putBoolean("refused:contacts", true).putString("theme", "dark").commit()
        val answers = PermissionAnswers(store, settings)
        assertTrue(answers.hasRefused("contacts"))
        // The settings file, which backups carry, keeps nothing of them; its own settings stay.
        assertEquals(mapOf("theme" to "dark"), settings.all)
        assertEquals(setOf("asked:contacts", "refused:contacts"), store.all.keys)
    }

    @Test
    fun answersAreWrittenOnlyToTheirOwnFile() {
        val settings = file(StoredFiles.SETTINGS)
        val store = file(StoredFiles.PERMISSION_ANSWERS)
        val answers = PermissionAnswers(store, settings)
        answers.noteAnswer("calendar", granted = false, rationale = true)
        assertTrue(answers.hasRefused("calendar"))
        assertTrue(settings.all.isEmpty())
        answers.noteAnswer("calendar", granted = true, rationale = false)
        assertFalse(answers.hasRefused("calendar"))
    }

    @Test
    fun everyBackupLeavesTheAnswersOut() {
        val xml = File("src/main/res/xml")
        val exclude = """<exclude domain="sharedpref" path="${StoredFiles.PERMISSION_ANSWERS}.xml" />"""
        assertTrue(File(xml, "backup_rules.xml").readText().contains(exclude))
        val extraction = File(xml, "data_extraction_rules.xml").readText()
        for (section in listOf("cloud-backup", "device-transfer")) {
            val body = extraction.substringAfter("<$section>").substringBefore("</$section>")
            assertTrue(section, body.contains(exclude))
        }
    }
}
