package io.github.xerootg.gemstone.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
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

    @Test
    fun aPlaceByAWayReadsBackAndIsItsOwnPin() {
        val pin = Pin.PlaceWay("0b7e-place", "transit", "com.google.android.apps.maps", "work | late", "Maps")
        assertEquals(pin, Pin.decode(pin.encoded))
        // The same place and way under other names is the same pin; another way is another pin.
        assertEquals(pin.identity, pin.copy(placeName = "office", appName = "Google Maps").identity)
        assertNotEquals(pin.identity, pin.copy(mode = "walk").identity)
        assertNotEquals(pin.identity, pin.copy(pkg = "com.waze").identity)
        assertNotEquals(pin.identity, Pin.Place("0b7e-place").identity)
        // A plain place pin still reads as it always did.
        assertEquals(Pin.Place("0b7e-place"), Pin.decode("place|0b7e-place"))
        assertNull(Pin.decode("placeway|id|transit"))
        assertNull(Pin.decode("placeway||transit|pkg|work|Maps"))
    }

    @Test
    fun aConversationLinkPinReadsBackByItsIdAndCarriesNoLink() {
        val pin = Pin.ChatLink("c1", "ana | b", "discord")
        assertEquals(pin, Pin.decode(pin.encoded))
        // The same link under another name is the same pin.
        assertEquals(pin.identity, pin.copy(name = "ana").identity)
        assertNotEquals(pin.identity, pin.copy(id = "c2").identity)
        assertNull(Pin.decode("chatlink|c1|ana"))
        assertNull(Pin.decode("chatlink||ana|discord"))
    }
}
