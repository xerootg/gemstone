package io.github.xerootg.zunelauncher.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DirectionsTest {
    @Test
    fun twoNumbersInRangeAreAPoint() {
        assertEquals(Destination.Point("47.6062", "-122.3321"), destinationOf("47.6062, -122.3321"))
        assertEquals(Destination.Point("47.6062", "-122.3321"), destinationOf(" 47.6062,-122.3321 "))
        assertEquals(Destination.Point("-33.9", "151.2"), destinationOf("-33.9 +151.2"))
        assertEquals(Destination.Point("0", "0"), destinationOf("0,0"))
    }

    @Test
    fun ordinaryDecimalSpellingsAreReadAndTidied() {
        assertEquals(Destination.Point("0.5", "-0.5"), destinationOf(".5, -.5"))
        assertEquals(Destination.Point("47.6062", "-122.3321"), destinationOf("047.6062, -122.3321"))
        assertEquals(Destination.Point("0.5", "0"), destinationOf("00.5, 000"))
        assertEquals(Destination.Point("47", "-122"), destinationOf("+47., -122."))
        assertEquals(Destination.Point("47.123456789012", "8.5"), destinationOf("47.123456789012 8.5"))
    }

    @Test
    fun aDoubledSignIsNotAPoint() {
        assertEquals(Destination.Address("+-47.6, -122.3"), destinationOf("+-47.6, -122.3"))
        assertEquals(Destination.Address("47.6, --122.3"), destinationOf("47.6, --122.3"))
        assertEquals(Destination.Address(". , 5"), destinationOf(". , 5"))
    }

    @Test
    fun otherScriptsDigitsAreAnAddressAsTyped() {
        // Full-width and Arabic-Indic digits, as some keyboards type them, are handed over as words.
        assertEquals(Destination.Address("４７ １２２"), destinationOf("４７ １２２"))
        assertEquals(Destination.Address("٤٧, ١٢٢"), destinationOf("٤٧, ١٢٢"))
        assertEquals(Destination.Address("४७ १२२"), destinationOf("४७ १२२"))
    }

    @Test
    fun anythingElseIsAnAddress() {
        assertEquals(Destination.Address("1 Main Street"), destinationOf(" 1 Main Street "))
        // Out of range, or more than two numbers, is not a point.
        assertEquals(Destination.Address("95, 10"), destinationOf("95, 10"))
        assertEquals(Destination.Address("10, 200"), destinationOf("10, 200"))
        assertEquals(Destination.Address("10, 20, 30"), destinationOf("10, 20, 30"))
        assertEquals(Destination.Address("221B Baker Street"), destinationOf("221B Baker Street"))
    }

    @Test
    fun aCommaAlwaysSeparatesTheTwoNumbers() {
        // A decimal comma is not a decimal point: "47,6" is latitude 47, longitude 6, and the
        // form says it reads coordinates, so the owner sees it before saving.
        assertEquals(Destination.Point("47", "6"), destinationOf("47,6"))
        assertEquals(Destination.Address("47,6, -122,3"), destinationOf("47,6, -122,3"))
    }

    @Test
    fun anAddressIsASearchWithEveryOddCharacterEncoded() {
        assertEquals("geo:0,0?q=1%20Main%20Street", geoAddress("home", destinationOf("1 Main Street")))
        assertEquals(
            "geo:0,0?q=Flat%203%2C%20%234%20%26%20%22B%22%20%28rear%29%3F%2B%3D%2F",
            geoAddress("home", destinationOf("Flat 3, #4 & \"B\" (rear)?+=/")),
        )
        assertEquals("geo:0,0?q=Stra%C3%9Fe%201%2C%20M%C3%BCnchen", geoAddress("x", destinationOf("Straße 1, München")))
    }

    @Test
    fun aPointCarriesTheNameAsItsLabel() {
        assertEquals("geo:47.6,-122.3?q=47.6,-122.3(work)", geoAddress("work", destinationOf("47.6, -122.3")))
        assertEquals(
            "geo:47.6,-122.3?q=47.6,-122.3(Mum%27s%20%28new%29%20place%20%26%20garden)",
            geoAddress("Mum's (new) place & garden", destinationOf("47.6 -122.3")),
        )
        assertEquals("geo:47.6,-122.3?q=47.6,-122.3", geoAddress(" ", destinationOf("47.6,-122.3")))
    }

    @Test
    fun guidanceIsOnlyForTheAppsThatOfferIt() {
        val street = destinationOf("1 Main St & 2nd Ave")
        val point = destinationOf("47.6, -122.3")
        assertEquals("google.navigation:q=1%20Main%20St%20%26%202nd%20Ave", guidanceAddress(GOOGLE_MAPS, street))
        assertEquals("google.navigation:q=47.6,-122.3", guidanceAddress(GOOGLE_MAPS, point))
        assertEquals("https://waze.com/ul?q=1%20Main%20St%20%26%202nd%20Ave&navigate=yes", guidanceAddress(WAZE, street))
        assertEquals("https://waze.com/ul?ll=47.6,-122.3&navigate=yes", guidanceAddress(WAZE, point))
        assertNull(guidanceAddress("net.osmand", street))
        assertNull(guidanceAddress("org.example.maps", point))
    }
}
