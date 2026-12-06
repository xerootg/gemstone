package io.github.xerootg.zunelauncher.sources.fdroid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** Which apps on the phone the catalogue offers an update for, and to which copies. */
class UpdatesTest {
    private val offered = OfferedVersion("3.0", 30, listOf("aa11"))

    @Test
    fun onlyANewerVersionCodeIsAnUpdate() {
        assertEquals(UpdateCheck.Available, updateCheck(offered, InstalledVersion("2.0", 20), listOf("aa11")))
        assertEquals(UpdateCheck.None, updateCheck(offered, InstalledVersion("3.0", 30), listOf("aa11")))
        assertEquals(UpdateCheck.None, updateCheck(offered, InstalledVersion("4.0", 40), listOf("aa11")))
        // Not on the phone, or no version that suits it: nothing to update.
        assertEquals(UpdateCheck.None, updateCheck(offered, null, emptyList()))
        assertEquals(UpdateCheck.None, updateCheck(null, InstalledVersion("2.0", 20), emptyList()))
    }

    @Test
    fun whereTheCatalogueNamesItsKeyTheCopyOnThePhoneMustBeSignedWithIt() {
        assertEquals(UpdateCheck.Elsewhere, updateCheck(offered, InstalledVersion("2.0", 20), listOf("bb22")))
        // A copy whose keys cannot be read counts as signed otherwise.
        assertEquals(UpdateCheck.Elsewhere, updateCheck(offered, InstalledVersion("2.0", 20), emptyList()))
        // Fingerprints are compared without regard to case, and any one of several keys will do.
        assertEquals(UpdateCheck.Available, updateCheck(offered, InstalledVersion("2.0", 20), listOf("cc33", "AA11")))
    }

    @Test
    fun whereTheCatalogueNamesNoKeyAnyNewerVersionIsOffered() {
        assertEquals(UpdateCheck.Available, updateCheck(offered.copy(signers = emptyList()), InstalledVersion("2.0", 20), listOf("bb22")))
    }

    @Test
    fun updatesAreFoundOnlyForAppsTheCatalogueKnowsAndAreSortedByName() {
        fun entry(id: String, name: String, code: Long?, signers: List<String> = emptyList()) =
            CatalogueEntry(id, name, "", null, 0, 0, emptyList(), null, update = code?.let { OfferedVersion("v$it", it, signers) })
        val entries = listOf(
            entry("b.zeta", "Zeta", 5),
            entry("a.alpha", "alpha", 9, listOf("aa11")),
            entry("c.same", "Same", 3),
            entry("d.none", "None", null),
        ).associateBy { it.id }
        val phone = object : InstalledApps {
            override fun version(packageName: String) = InstalledVersion("old", 3)
            override fun signers(packageName: String) = listOf("bb22")
        }
        val found = findUpdates(entries, listOf("b.zeta", "a.alpha", "c.same", "d.none", "e.unknown"), phone)
        assertEquals(listOf("a.alpha", "b.zeta"), found.map { it.entry.id })
        assertTrue(found[0].elsewhere)
        assertTrue(!found[1].elsewhere)
    }

    @Test
    fun theSignersAndSourceOfEachAppAreReadAndKept() {
        val index = """{"packages": {"a": {
            "metadata": {"sourceCode": "https://github.com/example/a"},
            "versions": {"x": {"file": {"name": "/a.apk", "sha256": "11", "size": 1},
              "manifest": {"versionCode": 2, "versionName": "2", "signer": {"sha256": ["AA11"]}}}}}}}"""
        val store = CatalogueStore(Files.createTempDirectory("fdroid").toFile().let { File(it, "kept") })
        val copy = store.begin()
        IndexParser(FdroidCanned.phone).parse(index.reader()) { copy.app(it) }
        copy.commit(CatalogueHead(1))
        val entry = store.load()!!.byId.getValue("a")
        assertEquals(OfferedVersion("2", 2, listOf("aa11")), entry.update)
        assertEquals("https://github.com/example/a", entry.sourceCode)
    }
}
