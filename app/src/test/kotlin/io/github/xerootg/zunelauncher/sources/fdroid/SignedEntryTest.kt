package io.github.xerootg.zunelauncher.sources.fdroid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class SignedEntryTest {
    @Test
    fun anEntrySignedWithThePinnedCertificateIsRead() {
        val bytes = signedFile(FdroidCanned.file("entry-signed.jar"), FdroidRepo.ENTRY_FILE, FdroidCanned.TEST_PIN)
        val entry = catalogueJson.decodeFromString(IndexEntry.serializer(), bytes.toString(Charsets.UTF_8))
        assertEquals(FdroidCanned.ENTRY_TIME, entry.timestamp)
        assertEquals("/index-v2.json", entry.index.name)
    }

    @Test
    fun theRealPinDoesNotAcceptTheTestSignature() {
        assertThrows(CatalogueRefused::class.java) { signedFile(FdroidCanned.file("entry-signed.jar"), FdroidRepo.ENTRY_FILE, FdroidRepo.FINGERPRINT) }
    }

    @Test
    fun anEntrySignedBySomeoneElseIsRefused() {
        assertThrows(CatalogueRefused::class.java) { signedFile(FdroidCanned.file("entry-other.jar"), FdroidRepo.ENTRY_FILE, FdroidCanned.TEST_PIN) }
    }

    @Test
    fun anEntryChangedAfterSigningIsRefused() {
        assertThrows(CatalogueRefused::class.java) { signedFile(FdroidCanned.file("entry-tampered.jar"), FdroidRepo.ENTRY_FILE, FdroidCanned.TEST_PIN) }
    }

    @Test
    fun anUnsignedEntryIsRefused() {
        assertThrows(CatalogueRefused::class.java) { signedFile(FdroidCanned.file("entry-unsigned.jar"), FdroidRepo.ENTRY_FILE, FdroidCanned.TEST_PIN) }
    }

    @Test
    fun aFileTheJarDoesNotHoldIsRefused() {
        assertThrows(CatalogueRefused::class.java) { signedFile(FdroidCanned.file("entry-signed.jar"), "index-v1.json", FdroidCanned.TEST_PIN) }
    }
}
