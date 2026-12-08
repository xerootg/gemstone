package io.github.xerootg.gemstone.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PinTest {
    @Test
    fun aPlacePinReadsBackByItsId() {
        val pin = Pin.Place("0b7e-place")
        assertEquals("place|0b7e-place", pin.encoded)
        assertEquals(pin, Pin.decode(pin.encoded))
    }

    @Test
    fun theOtherPinsStillRead() {
        assertEquals(Pin.App("com.example/.Main#0"), Pin.decode("app|com.example/.Main#0"))
        assertEquals(Pin.Contact("lk", 7, "Sam | Lee"), Pin.decode("contact|lk|7|Sam | Lee"))
        assertNull(Pin.decode("place"))
    }

    @Test
    fun aContactMethodPinReadsBackWithEverythingItKept() {
        val pin = Pin.Method("0r1-2|3", "Ana | B", "vnd.android.cursor.item/vnd.com.whatsapp.profile", "com.whatsapp", "Message +1 555 0100", "WhatsApp")
        assertEquals(pin, Pin.decode(pin.encoded))
        // The same row under another name for the person or the app is the same pin.
        assertEquals(pin.identity, pin.copy(name = "Ana B", appName = "WA").identity)
        assertNull(Pin.decode("method|lk|mime"))
        assertNull(Pin.decode("method||mime|pkg|text|name|app"))
    }
}
