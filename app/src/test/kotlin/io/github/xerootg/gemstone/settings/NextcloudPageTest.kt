package io.github.xerootg.gemstone.settings

import io.github.xerootg.gemstone.nextcloud.Nextcloud
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NextcloudPageTest {
    @Test
    fun editingTheAddressStopsAStartBeingAskedAndAWaitButNothingElse() {
        assertTrue(editStops(Nextcloud.Phase.Starting("https://cloud.example/")))
        assertTrue(editStops(Nextcloud.Phase.Waiting("https://cloud.example/", "page")))
        assertFalse(editStops(Nextcloud.Phase.Finishing("https://cloud.example/")))
        assertFalse(editStops(Nextcloud.Phase.SignedOut("https://cloud.example/")))
    }

    @Test
    fun whileAGrantIsKeptTheAddressReadsItsServerAndCannotBeEdited() {
        // The owner had typed another address by the time access was granted.
        val finishing = addressField(Nextcloud.Phase.Finishing("http://cloud.example/"), "https://other.example")
        assertEquals(AddressField("http://cloud.example/", editable = false, plainHttp = true), finishing)
        assertEquals(AddressField("https://cloud.example/", editable = false, plainHttp = false), addressField(Nextcloud.Phase.Finishing("https://cloud.example/"), "http://other.example"))
    }

    @Test
    fun onceTheGrantIsKeptOrNotTheAddressIsTheOwnersAgain() {
        assertEquals(AddressField("http://other.example", editable = true, plainHttp = true), addressField(Nextcloud.Phase.SignedOut("https://cloud.example/"), "http://other.example"))
        assertEquals(AddressField("", editable = true, plainHttp = false), addressField(Nextcloud.Phase.SignedOut(), ""))
        // While waiting, the warning follows the server asked.
        assertEquals(AddressField("cloud.example", editable = true, plainHttp = true), addressField(Nextcloud.Phase.Waiting("http://cloud.example/", "page"), "cloud.example"))
    }
}
