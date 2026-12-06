package io.github.xerootg.zunelauncher.backup

import android.app.Application
import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class PreferenceFileTest {
    @Test
    fun `a replacement keeps every type and drops what it does not hold`() {
        val prefs = RuntimeEnvironment.getApplication().getSharedPreferences("test", Context.MODE_PRIVATE)
        prefs.edit().putString("gone", "old").commit()
        val values = mapOf("text" to "a", "flag" to true, "int" to 3, "long" to 4L, "float" to 1.5f, "set" to setOf("x", "y"))
        PreferenceFile(prefs).replace(values)
        assertEquals(values, PreferenceFile(prefs).read())
    }
}
