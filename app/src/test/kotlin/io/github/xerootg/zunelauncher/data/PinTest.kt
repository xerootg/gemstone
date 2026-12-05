package io.github.xerootg.zunelauncher.data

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
}
