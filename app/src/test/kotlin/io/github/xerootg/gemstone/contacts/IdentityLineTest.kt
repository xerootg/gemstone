package io.github.xerootg.gemstone.contacts

import io.github.xerootg.gemstone.data.ContactMethods
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The dim line under a contact's name on their page. */
class IdentityLineTest {
    @Test
    fun theFirstNumberComesFirst() {
        val methods = ContactMethods(listOf("mobile" to "+1 555 0100", "work" to "+1 555 0101"), listOf("home" to "ana@example.org"))
        assertEquals("+1 555 0100", identityLine(methods))
    }

    @Test
    fun withoutANumberTheFirstAddress() {
        assertEquals("ana@example.org", identityLine(ContactMethods(emptyList(), listOf("home" to "ana@example.org"))))
    }

    @Test
    fun nothingUntilReadOrWithNeither() {
        assertNull(identityLine(null))
        assertNull(identityLine(ContactMethods(emptyList(), emptyList())))
    }
}
