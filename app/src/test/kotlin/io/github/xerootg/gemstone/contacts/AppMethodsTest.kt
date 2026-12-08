package io.github.xerootg.gemstone.contacts

import android.app.Application
import android.content.Intent
import io.github.xerootg.gemstone.data.Pin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.kxml2.io.KXmlParser
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.StringReader

/**
 * A contact's rows become ways to reach them only where an installed app owns the row and opens
 * it, each named by its app and its own words; a pin finds its row again by what it kept.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AppMethodsTest {
    private fun row(id: Long, account: String?, mime: String, data3: String?, data2: String? = null, data4: String? = null) =
        DataRow(id, mime, account, mapOf("data2" to data2, "data3" to data3, "data4" to data4))

    @Test
    fun signalAndWhatsAppRowsAreNamedByTheirAppAndOwnWords() {
        val rows = listOf(
            row(1, "com.google", Phone, "+1 555 0100"),
            row(2, WhatsAppPkg, WhatsAppChat, "Message +1 555 0100", data2 = "WhatsApp"),
            row(3, SignalPkg, SignalChat, "Message +1 555 0100", data2 = "Signal"),
            row(4, SignalPkg, SignalCall, "Signal call +1 555 0100", data2 = "Signal"),
            // A synced account's own field, which no app opens.
            row(5, "com.google", "vnd.com.google.cursor.item/contact_misc", "something"),
            // An account no installed app owns.
            row(6, "org.example.gone", "vnd.android.cursor.item/vnd.org.example.chat", "Chat"),
        )
        val methods = methodsFrom(rows, FakeLook())
        assertEquals(listOf("Signal", "Signal", "WhatsApp"), methods.map { it.appName })
        assertEquals(listOf("Message +1 555 0100", "Signal call +1 555 0100", "Message +1 555 0100"), methods.map { it.text })
        assertEquals(listOf(3L, 4L, 2L), methods.map { it.dataId })
        // Signal's call screen takes only callers that may place calls, which this launcher never may.
        assertEquals(listOf(null, CallsOnly, null), methods.map { it.blocked })
    }

    @Test
    fun theAppsOwnDeclaredColumnsComeFirstAndTheSameWordsShowOnce() {
        val declared = mapOf(WhatsAppPkg to mapOf(WhatsAppVoice to DataKind(WhatsAppVoice, "data2", "data4")))
        val rows = listOf(
            row(7, WhatsAppPkg, WhatsAppVoice, "Voice call", data4 = "Voice call +1 555 0100"),
            row(8, WhatsAppPkg, WhatsAppVoice, "Voice call", data4 = "Voice call +1 555 0100"),
            row(9, WhatsAppPkg, WhatsAppChat, null, data2 = "WhatsApp"),
        )
        val methods = methodsFrom(rows, FakeLook(kinds = declared))
        assertEquals(listOf("Voice call +1 555 0100", "WhatsApp"), methods.map { it.text })
    }

    @Test
    fun aDeclaredKindIsReadOnlyFromTheColumnsItDeclares() {
        val declared = mapOf(SignalPkg to mapOf(SignalChat to DataKind(SignalChat, "data2", null)))
        val methods = methodsFrom(listOf(row(5, SignalPkg, SignalChat, "Message +1 555 0100", data2 = "Signal message")), FakeLook(kinds = declared))
        assertEquals(listOf("Signal message"), methods.map { it.text })
    }

    @Test
    fun aRowOpensInItsOwnAppByItsAddressAndType() {
        val intent = openIntent(42, SignalChat, SignalPkg)
        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertEquals("content://com.android.contacts/data/42", intent.data.toString())
        assertEquals(SignalChat, intent.type)
        assertEquals(SignalPkg, intent.`package`)
    }

    @Test
    fun aPinFindsItsRowByAppKindAndWordsAndNeverGuessesBetweenSeveral() {
        val pin = Pin.Method("lk", "Ana", WhatsAppChat, WhatsAppPkg, "Message +1 555 0100", "WhatsApp")
        val chat = AppMethod(11, WhatsAppChat, WhatsAppPkg, "WhatsApp", "Message +1 555 0100", null)
        val reworded = chat.copy(dataId = 12, text = "Message +15550100")
        val other = chat.copy(dataId = 13, text = "Message +1 555 0199")
        assertEquals(chat, pick(pin, listOf(other, chat)))
        // Written differently on this phone, but the only chat that app gives them.
        assertEquals(reworded, pick(pin, listOf(reworded)))
        assertNull(pick(pin, listOf(reworded, other)))
        assertNull(pick(pin, listOf(chat.copy(mime = WhatsAppVoice))))
    }

    @Test
    fun aPinThatCannotBeOpenedSaysWhy() {
        val pin = Pin.Method("lk", "Ana", SignalChat, SignalPkg, "Message +1 555 0100", "Signal")
        val chat = AppMethod(3, SignalChat, SignalPkg, "Signal", "Message +1 555 0100", null)
        assertEquals(MethodState.Ready(chat), methodState(pin, access = true, app = AppPresence.Ready, methods = listOf(chat)))
        assertNull(methodLine(MethodState.Ready(chat), pin))
        val cases = mapOf(
            methodState(pin, access = false, app = AppPresence.Ready, methods = listOf(chat)) to "opens once contacts access is allowed; tap to allow it",
            methodState(pin, access = true, app = AppPresence.Ready, methods = null) to "hold to remove: Ana is no longer in your contacts",
            methodState(pin, access = true, app = AppPresence.Missing, methods = emptyList()) to "hold to remove: Signal is not installed",
            methodState(pin, access = true, app = AppPresence.Off, methods = emptyList()) to "opens once Signal is turned on again",
            methodState(pin, access = true, app = AppPresence.Ready, methods = emptyList()) to "hold to remove: Signal no longer offers this",
            MethodState.Unreadable to "contacts could not be read just now; tap to try again",
        )
        for ((state, line) in cases) assertEquals(line, methodLine(state, pin))
        // A contact only the app added leaves with the app; the app's going is what is said.
        assertEquals(MethodState.AppGone, methodState(pin, access = true, app = AppPresence.Missing, methods = null))
        // Its contacts also leave while it is turned off, but come back with it.
        assertEquals(MethodState.AppOff, methodState(pin, access = true, app = AppPresence.Off, methods = null))
        val call = chat.copy(mime = SignalCall, blocked = CallsOnly)
        assertEquals(CallsOnly, methodLine(MethodState.Ready(call), pin))
    }

    @Test
    fun anAppsContactsDescriptionGivesItsKindsAndColumns() {
        val xml = """
            <ContactsSource xmlns:android="http://schemas.android.com/apk/res/android">
                <ContactsDataKind android:mimeType="$SignalChat" android:summaryColumn="data2" android:detailColumn="data3"/>
                <ContactsDataKind android:mimeType="$SignalCall" android:summaryColumn="data2"/>
                <ContactsDataKind android:summaryColumn="data2"/>
            </ContactsSource>
        """.trimIndent()
        val parser = KXmlParser().apply {
            setFeature(org.xmlpull.v1.XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
            setInput(StringReader(xml))
        }
        assertEquals(
            mapOf(SignalChat to DataKind(SignalChat, "data2", "data3"), SignalCall to DataKind(SignalCall, "data2", null)),
            readKinds(parser),
        )
    }
}
